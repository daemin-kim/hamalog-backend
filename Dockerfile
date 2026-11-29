# Hamalog 운영 이미지
# CI(.github/workflows/deploy-main.yml)가 ./gradlew bootJar 로 만든 jar 를 담아 ghcr.io/daemin-kim/hamalog-backend 로 올린다.
# 실행 설정(메모리·비밀값)은 deploy/docker-compose.yml 과 서버 .env 가 넣는다.
FROM eclipse-temurin:21-jre-alpine

# curl: 헬스체크, tzdata: 컨테이너 시간대
RUN apk add --no-cache curl tzdata \
    && addgroup -S -g 10001 hamalog \
    && adduser -S -D -H -u 10001 -G hamalog hamalog \
    && mkdir -p /app/logs /data/hamalog/images \
    && chown -R hamalog:hamalog /app /data/hamalog

WORKDIR /app
COPY --chown=hamalog:hamalog build/libs/*.jar /app/app.jar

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
