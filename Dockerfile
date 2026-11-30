# Hamalog 운영 이미지
# CI(.github/workflows/deploy-main.yml)가 ./gradlew bootJar 로 만든 jar 를 담아 ghcr.io/daemin-kim/hamalog-backend 로 올린다.
# 실행 설정(메모리·비밀값)은 deploy/docker-compose.yml 과 서버 .env 가 넣는다.
#
# 베이스 이미지는 digest 로 고정한다 (같은 커밋이면 같은 JRE). JRE·Alpine 보안 패치를 받으려면 한 달에 한 번쯤 갱신:
#   docker buildx imagetools inspect eclipse-temurin:21-jre-alpine | grep -m1 Digest   → 아래 @sha256: 값 교체
FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70

# curl: 헬스체크, tzdata: 컨테이너 시간대
# 앱 계정(hamalog)은 로그·업로드 폴더에만 쓸 수 있다. /app 과 jar 는 root 소유·읽기 전용 (앱이 털려도 jar 를 바꿔치기 못 함)
RUN apk add --no-cache curl tzdata \
    && addgroup -S -g 10001 hamalog \
    && adduser -S -D -H -u 10001 -G hamalog hamalog \
    && mkdir -p /app/logs /data/hamalog/images \
    && chown hamalog:hamalog /app/logs /data/hamalog/images

WORKDIR /app
COPY --chown=root:root --chmod=0444 build/libs/*.jar /app/app.jar

ENV TZ=Asia/Seoul \
    SPRING_PROFILES_ACTIVE=prod \
    LOG_DIR=/app/logs \
    FILE_UPLOAD_DIR=/data/hamalog/images \
    JAVA_OPTS="-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError"

USER hamalog
EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=120s --retries=4 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1

# exec: java 가 PID 1 이 되어 SIGTERM 을 받는다 (graceful shutdown)
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
