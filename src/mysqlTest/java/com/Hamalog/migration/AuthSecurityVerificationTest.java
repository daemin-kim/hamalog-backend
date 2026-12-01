package com.Hamalog.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.HamalogApplication;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.request.TermsAgreementRequest;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.security.LoginIds;
import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.security.jwt.RevokedSessionRegistry;
import com.Hamalog.service.auth.AuthenticationService;
import com.Hamalog.service.auth.MemberRegistrationService;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 실제 MySQL·Redis 에서 보는 인증 보안 회귀 (2026-11 보안 점검). scripts/verify-mysql-migrations.sh 로 실행한다.
 *
 * <p>로그인 ID 와 MySQL {@code utf8mb4_unicode_ci}:
 *
 * <ol>
 *   <li>위험이 실제인지: 점검에서 찾은 변형 ID(무시 문자 U+06DE·U+200B, \u00DF=ss, 아라비아-인도 숫자, 결합 라틴 글자,
 *       전각 글자)가 MySQL 에서 같은 member 행을 찾는다.</li>
 *   <li>고친 형식이 충분한지: 출력 가능한 ASCII 끼리는 대소문자 말고 같은 글자가 없고 무시되는 글자도 없다 →
 *       앞뒤 공백을 지우고 소문자로 바꾼 ASCII 이메일만 받으면({@link LoginIds#PATTERN}) 자바의 같음 = DB 의 같음.
 *       그래서 login_id 를 바이너리 콜레이션으로 옮기는 마이그레이션은 하지 않는다 (기존 대소문자 섞인 행도 그대로 찾는다).</li>
 *   <li>앱(prod 프로필, 실제 Redis): 형식 검사를 거치지 않고 서비스를 직접 불러도 로그인 잠금은 DB 가 찾은 회원 ID 로 세어
 *       변형 ID 로 새 횟수를 받지 못하고, 가입은 소셜 내부 ID 와 DB 에서 같은 ID 를 거절한다.</li>
 * </ol>
 *
 * <p>Redis 쓰기 실패(운영 Redis 는 {@code noeviction} — 메모리가 차면 쓰기가 OOM 오류, 읽기는 됨): 로그아웃·세션 종료·
 * 토큰 차단·로그인 잠금이 막히는 쪽(fail-closed)으로 동작하는지 실제 Redis 의 maxmemory 를 줄여 확인한다.
 *
 * <p>Redis 데이터 유실(FLUSHDB — 서버 재구성·영속성 없는 재시작과 같은 결과): 로그아웃한 access token 이 표식 확인 뒤 DB 로 다시 막히는지
 * 실제 Redis 를 비우고 확인한다 (2026-12-01 복구 훈련에서 재현한 구멍).
 */
@DisplayName("MySQL·Redis: 로그인 ID 콜레이션·잠금·예약 도메인, Redis 쓰기 실패 시 막히는 쪽")
class AuthSecurityVerificationTest {

    private static final String JDBC_OPTIONS =
            "sslMode=REQUIRED&characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=true";
    private static final String PASSWORD = "Victim1234!";
    /** 다른 검증 DB 의 회원 ID 와 겹치지 않게 (같은 Redis 를 쓰므로 잠금 키 login_lock:m:<id> 가 섞이지 않게) */
    private static final long FIRST_MEMBER_ID = 9_000_000L;
    /** RevokedSessionRegistry 가 Redis 데이터 유실을 알아보는 표식 */
    private static final String MARKER_KEY = "session_revoked:__marker__";

    private static String host;
    private static String port;
    private static String database;
    private static String rootPassword;
    private static ConfigurableApplicationContext app;
    private static JdbcTemplate jdbc;
    private static final List<Long> createdMemberIds = new ArrayList<>();

    @BeforeAll
    static void startAppOnFreshSchema() throws Exception {
        port = System.getProperty("verify.mysql.port");
        assertThat(port).as("scripts/verify-mysql-migrations.sh 로 실행하세요").isNotBlank();
        host = System.getProperty("verify.mysql.host", "127.0.0.1");
        database = System.getProperty("verify.mysql.database", "hamalog") + "_loginid";
        rootPassword = System.getProperty("verify.mysql.root-password");
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));

        try (Connection c = DriverManager.getConnection(jdbcUrl("mysql"), "root", rootPassword);
             Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS `" + database + "`");
            s.execute("CREATE DATABASE `" + database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
        Flyway.configure().dataSource(jdbcUrl(database), "root", rootPassword).locations("classpath:db/migration")
                .load().migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(database), "root", rootPassword));
        jdbc.execute("ALTER TABLE member AUTO_INCREMENT = " + FIRST_MEMBER_ID);
        app = startApp();
    }

    @AfterAll
    static void stopApp() {
        if (app == null) {
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            RedisTemplate<String, Object> redis = app.getBean("redisTemplate", RedisTemplate.class);
            for (Long id : createdMemberIds) {
                redis.delete(List.of("login_fail:m:" + id, "login_lock:m:" + id));
            }
            redis.delete("oom-probe");
        } finally {
            app.close();
        }
    }

    @Test
    @DisplayName("member.login_id 는 utf8mb4_unicode_ci — 점검의 변형 ID 들이 같은 행을 찾는다 (위험이 실제), 그리고 모두 형식에서 거절된다")
    void collationVariantsMatchTheSameRowAndAreRejectedByFormat() {
        assertThat(jdbc.queryForObject("SELECT COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'member' AND COLUMN_NAME = 'login_id'", String.class, database))
                .isEqualTo("utf8mb4_unicode_ci");
        String victim = "glass12345@hamalog.com";
        jdbc.update("INSERT INTO member (login_id, password, nickname) VALUES (?, 'x', 'n')", victim);

        List<String> variants = List.of(
                "gl\u06DEass12345@hamalog.com",          // 무시 문자 U+06DE
                "gl\u06DE\u06DEass12345@hamalog.com",
                "glass12345@hamalog.com\u200B",          // 폭 없는 공백 (무시 문자)
                "gla\u00DF12345@hamalog.com",            // \u00DF = ss
                "glass\u06612345@hamalog.com",           // 아라비아-인도 숫자 1
                "glass12345@h\u0363malog.com",           // 결합 라틴 글자 a
                "\uFF47lass12345@hamalog.com",           // 전각 \uFF47
                "GLASS12345@HAMALOG.COM");
        for (String variant : variants) {
            assertThat(count("SELECT COUNT(*) FROM member WHERE login_id = ?", variant))
                    .as("MySQL 이 %s 를 같은 행으로 본다", escape(variant)).isEqualTo(1);
            boolean ascii = variant.chars().allMatch(ch -> ch >= 0x21 && ch <= 0x7E);
            assertThat(LoginIds.isAcceptable(LoginIds.normalize(variant)))
                    .as("형식 검사 %s", escape(variant)).isEqualTo(ascii);
            if (ascii) {
                assertThat(LoginIds.normalize(variant)).isEqualTo(victim);
            }
        }
        // Kelvin 기호 K(U+212A)는 소문자로 바꾸면 ASCII k 가 된다 → 정규화한 값이 곧 DB 가 찾는 값
        String kelvin = "\u212Aakao_1@oauth2.internal";
        assertThat(LoginIds.normalize(kelvin)).isEqualTo("kakao_1@oauth2.internal");
    }

    @Test
    @DisplayName("출력 가능한 ASCII 끼리는 대소문자 쌍만 같고 무시되는 글자가 없다 → 소문자 ASCII 정규화면 자바의 같음 = DB 의 같음")
    void printableAsciiHasNoHiddenEquivalences() {
        String collation = jdbc.queryForObject("SELECT COLLATION_NAME FROM information_schema.COLUMNS WHERE "
                + "TABLE_SCHEMA = ? AND TABLE_NAME = 'member' AND COLUMN_NAME = 'login_id'", String.class, database);
        jdbc.execute("DROP TABLE IF EXISTS ascii_probe");
        jdbc.execute("CREATE TABLE ascii_probe (code INT PRIMARY KEY, c VARCHAR(4) CHARACTER SET utf8mb4 COLLATE "
                + collation + " NOT NULL)");
        for (int code = 0x21; code <= 0x7E; code++) {
            jdbc.update("INSERT INTO ascii_probe (code, c) VALUES (?, ?)", code, String.valueOf((char) code));
        }

        List<String> equalPairs = jdbc.queryForList("SELECT CONCAT(a.code, '=', b.code) FROM ascii_probe a "
                + "JOIN ascii_probe b ON a.c = b.c AND a.code < b.code ORDER BY a.code", String.class);
        List<String> casePairs = new ArrayList<>();
        for (int i = 0; i < 26; i++) {
            casePairs.add(('A' + i) + "=" + ('a' + i));
        }
        assertThat(equalPairs).as("같다고 보는 ASCII 쌍").containsExactlyElementsOf(casePairs);
        assertThat(jdbc.queryForList("SELECT code FROM ascii_probe WHERE CONCAT('x', c, 'y') = 'xy'", Integer.class))
                .as("무시되는 ASCII 글자").isEmpty();
        // PAD SPACE: 뒤 공백은 무시된다 — 그래서 형식은 공백(0x20)을 받지 않고 정규화가 앞뒤 공백을 지운다
        assertThat(jdbc.queryForObject("SELECT 'a' = 'a  ' COLLATE " + collation, Integer.class)).isEqualTo(1);
        jdbc.execute("DROP TABLE ascii_probe");
    }

    @Test
    @DisplayName("앱: 잠긴 계정은 DB 가 같은 행으로 보는 변형 ID 로 맞는 비밀번호를 보내도 429 (형식 검사를 거치지 않는 호출도, 잠금 키 = 회원 ID)")
    void lockoutIsCountedByMemberIdOnMySql() {
        AuthenticationService auth = app.getBean(AuthenticationService.class);
        MemberRepository members = app.getBean(MemberRepository.class);
        Member member = saveMember("lock");
        String victim = member.getLoginId();

        for (int i = 1; i <= 9; i++) {
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(victim, "Wrong1234!"))
                    .isInstanceOf(BadCredentialsException.class);
        }
        assertThatThrownBy(() -> auth.authenticateAndGenerateToken(victim, "Wrong1234!"))
                .isInstanceOfSatisfying(DetailedCustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED));

        List<String> variants = List.of(
                victim.substring(0, 2) + "\u06DE" + victim.substring(2),
                java.util.regex.Pattern.compile("[0-9]").matcher(victim)
                        .replaceFirst(m -> String.valueOf((char) ('\u0660' + (m.group().charAt(0) - '0')))),
                victim.replace("@hamalog", "@h\u0363malog"),
                victim.toUpperCase());
        for (String variant : variants) {
            assertThat(members.findMemberIdByLoginId(variant)).as("MySQL 은 %s 로 같은 회원을 찾는다", escape(variant))
                    .contains(member.getMemberId());
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(variant, PASSWORD))
                    .as("변형 %s 도 잠겨 있다", escape(variant))
                    .isInstanceOfSatisfying(DetailedCustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED));
        }
    }

    @Test
    @DisplayName("앱: 소셜 내부 ID 와 DB 에서 같은 ID(kakao_<id>@oauth2.\u0365nternal)로는 가입할 수 없다, 같은 로컬 부분의 다른 도메인은 된다")
    void signupRejectsDbEquivalentOfSocialLoginId() {
        MemberRegistrationService registration = app.getBean(MemberRegistrationService.class);
        MemberRepository members = app.getBean(MemberRepository.class);
        long kakaoId = 5_000_000_000L + System.nanoTime() % 1_000_000;
        String squat = "kakao_" + kakaoId + "@oauth2.\u0365nternal";
        assertThat(LoginIds.isReservedSocialLoginId(squat)).as("자바 정규형만으로는 못 잡는다 (점검 재현)").isFalse();

        assertThatThrownBy(() -> registration.registerMember(signup(squat, "01099998888")))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.RESERVED_EMAIL_DOMAIN));
        assertThat(count("SELECT COUNT(*) FROM member WHERE login_id = ?", "kakao_" + kakaoId + "@oauth2.internal"))
                .as("가입이 롤백됐다").isZero();

        // 실제 소셜 회원과 로컬 부분만 같은 이메일 가입은 막지 않는다
        String socialId = "kakao_" + (kakaoId + 1) + "@" + LoginIds.SOCIAL_INTERNAL_DOMAIN;
        members.save(Member.builder().loginId(socialId).password("x").nickName("카카오").createdAt(LocalDateTime.now())
                .build());
        String sameLocalPart = "kakao_" + (kakaoId + 1) + "@example.com";
        registration.registerMember(signup(sameLocalPart, "01099997777"));
        assertThat(count("SELECT COUNT(*) FROM member WHERE login_id = ?", sameLocalPart)).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis 쓰기가 OOM(noeviction)으로 막혀도 로그아웃한 토큰·끝난 세션은 막히고(다른 인스턴스·재시작 포함), 잠긴 계정은 잠긴 채, 잠금은 계속 센다")
    void redisWriteFailureFailsClosed() {
        AuthenticationService auth = app.getBean(AuthenticationService.class);
        JwtTokenProvider jwt = app.getBean(JwtTokenProvider.class);
        @SuppressWarnings("unchecked")
        RedisTemplate<String, Object> redis = app.getBean("redisTemplate", RedisTemplate.class);
        Member loggedOut = saveMember("oom-out");
        Member preLocked = saveMember("oom-locked");
        Member counted = saveMember("oom-count");
        LoginResponse session = auth.authenticateAndGenerateToken(loggedOut.getLoginId(), PASSWORD);
        String sid = jwt.getSessionIdFromToken(session.token());
        for (int i = 1; i <= 9; i++) {
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(preLocked.getLoginId(), "Wrong1234!"))
                    .isInstanceOf(BadCredentialsException.class);
        }
        assertThatThrownBy(() -> auth.authenticateAndGenerateToken(preLocked.getLoginId(), "Wrong1234!"))
                .isInstanceOf(DetailedCustomException.class);

        try {
            setRedisMaxMemory(redis, "1");
            assertThatThrownBy(() -> redis.opsForValue().set("oom-probe", "1"))
                    .as("Redis 쓰기가 실제로 막혔다 (OOM)").isInstanceOf(Exception.class);

            // 로그아웃: Redis 기록(차단 목록·종료 세션)은 실패해도 토큰은 막히고 refresh 도 안 된다
            auth.logoutUser(session.token());
            assertThat(jwt.validateToken(session.token())).as("로그아웃한 access token").isFalse();
            assertThatThrownBy(() -> auth.refreshAccessToken(session.refreshToken()))
                    .isInstanceOfSatisfying(CustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFRESH_TOKEN_REVOKED));
            // 메모리 기록이 없는 다른 인스턴스·재시작한 인스턴스도 막는다 (기동 시 쓰기 시험 → DB 확인)
            RevokedSessionRegistry restarted = new RevokedSessionRegistry(redis,
                    app.getBean(LoginHistoryRepository.class), app.getEnvironment().getRequiredProperty("jwt.expiry", Long.class));
            restarted.probeRedisWrite();
            assertThat(restarted.isVerifyingWithDb()).isTrue();
            assertThat(restarted.isRevoked(sid)).as("재시작 뒤에도 끝난 세션").isTrue();

            // 쓰기가 막히기 전에 잠긴 계정: 맞는 비밀번호도 429 (Redis 잠금을 읽어 이어받음)
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(preLocked.getLoginId(), PASSWORD))
                    .isInstanceOfSatisfying(DetailedCustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED));
            // 쓰기가 막힌 동안의 실패도 센다 (메모리) → 10번째에 잠긴다
            for (int i = 1; i <= 9; i++) {
                assertThatThrownBy(() -> auth.authenticateAndGenerateToken(counted.getLoginId(), "Wrong1234!"))
                        .isInstanceOf(BadCredentialsException.class);
            }
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(counted.getLoginId(), "Wrong1234!"))
                    .isInstanceOfSatisfying(DetailedCustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_TEMPORARILY_LOCKED));
            assertThatThrownBy(() -> auth.authenticateAndGenerateToken(counted.getLoginId(), PASSWORD))
                    .isInstanceOf(DetailedCustomException.class);
        } finally {
            setRedisMaxMemory(redis, "0");
        }
    }

    @Test
    @DisplayName("Redis 가 비면(FLUSHDB) 표식으로 알아채 DB 로 확인 - 차단 목록·종료 기록이 사라져도 로그아웃한 access token 은 401, 살아 있는 세션은 200 (돌고 있는 다른 인스턴스·비운 뒤 새로 뜬 앱)")
    void emptiedRedisKeepsLoggedOutTokensRejected() throws Exception {
        AuthenticationService auth = app.getBean(AuthenticationService.class);
        JwtTokenProvider jwt = app.getBean(JwtTokenProvider.class);
        @SuppressWarnings("unchecked")
        RedisTemplate<String, Object> redis = app.getBean("redisTemplate", RedisTemplate.class);
        LoginHistoryRepository loginHistory = app.getBean(LoginHistoryRepository.class);
        long accessTokenMs = app.getEnvironment().getRequiredProperty("jwt.expiry", Long.class);
        LoginResponse live = auth.authenticateAndGenerateToken(saveMember("flush-live").getLoginId(), PASSWORD);
        LoginResponse out = auth.authenticateAndGenerateToken(saveMember("flush-out").getLoginId(), PASSWORD);
        String liveSid = jwt.getSessionIdFromToken(live.token());
        String outSid = jwt.getSessionIdFromToken(out.token());
        auth.logoutUser(out.token());
        assertThat(redis.hasKey("jwt_blacklist:" + out.token())).isTrue();
        assertThat(redis.hasKey("session_revoked:" + outSid)).isTrue();

        // 이 로그아웃을 메모리에 갖고 있지 않은 다른 인스턴스, 오래전에 만든 표식이 있는 평소 상태 (Redis 만 본다).
        // 표식을 방금 만든 Redis(이 테스트의 앱이 기동하며 만듦)에 뜬 인스턴스는 그 뒤 31분 동안 DB 로도 보므로 만든 시각을 옛날로
        redis.opsForValue().set(MARKER_KEY, "2026-01-01T00:00:00Z verify");
        RevokedSessionRegistry other = new RevokedSessionRegistry(redis, loginHistory, accessTokenMs);
        other.afterSingletonsInstantiated();
        assertThat(other.isVerifyingWithDb()).isFalse();
        assertThat(other.isRevoked(outSid)).as("Redis 의 종료 기록").isTrue();

        flushRedis(redis);
        assertThat(other.isRevoked(outSid)).as("표식 확인 전: 종료 기록이 사라져 살아 있다고 본다 (복구 훈련에서 재현한 구멍)").isFalse();
        other.checkRedisMarker();
        assertThat(other.isVerifyingWithDb()).isTrue();
        assertThat(other.isRevoked(outSid)).as("DB 의 세션 종료로 막힌다").isTrue();
        assertThat(other.isRevoked(liveSid)).isFalse();
        assertThat(redis.hasKey(MARKER_KEY)).as("표식을 다시 만든다").isTrue();
        assertThat(redis.getExpire(MARKER_KEY)).as("표식은 TTL 없음").isEqualTo(-1L);

        // 서버 재구성: Redis 가 빈 채로 앱이 새로 뜬다 (메모리 기록도 없음) - 차단 목록에도 없지만 DB 로 401
        flushRedis(redis);
        try (ConfigurableApplicationContext restarted = startApp()) {
            assertThat(restarted.getBean(RevokedSessionRegistry.class).isVerifyingWithDb()).isTrue();
            int httpPort = ((WebServerApplicationContext) restarted).getWebServer().getPort();
            assertThat(get(httpPort, "/auth/sessions", out.token()).statusCode()).as("로그아웃한 access token").isEqualTo(401);
            HttpResponse<String> liveResponse = get(httpPort, "/auth/sessions", live.token());
            assertThat(liveResponse.statusCode()).as("살아 있는 세션 → %s", liveResponse.body()).isEqualTo(200);
        }
    }

    private static void flushRedis(RedisTemplate<String, Object> redis) {
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
    }

    private static HttpResponse<String> get(int httpPort, String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + httpPort + path))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "hamalog-migration-verify/1.0")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private Member saveMember(String prefix) {
        Member member = app.getBean(MemberRepository.class).save(Member.builder()
                .loginId(prefix + System.nanoTime() % 1_000_000 + "@hamalog.com")
                .password(app.getBean(PasswordEncoder.class).encode(PASSWORD))
                .name("회원").nickName("회원").createdAt(LocalDateTime.now()).build());
        createdMemberIds.add(member.getMemberId());
        return member;
    }

    private static void setRedisMaxMemory(RedisTemplate<String, Object> redis, String maxMemory) {
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().setConfig("maxmemory-policy", "noeviction");
            connection.serverCommands().setConfig("maxmemory", maxMemory);
            return null;
        });
    }

    private SignupRequest signup(String loginId, String phone) {
        TermsAgreementRequest terms = new TermsAgreementRequest(
                new TermsAgreementRequest.RequiredTerms(true, true, true, true),
                new TermsAgreementRequest.OptionalTerms(false, false, false),
                app.getEnvironment().getRequiredProperty("hamalog.terms.version"));
        return new SignupRequest(loginId, "Attack123!", "가입자", "가입자", phone, LocalDate.of(1990, 1, 1), terms);
    }

    private static long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder();
        value.codePoints().forEach(cp -> sb.append(cp >= 0x21 && cp <= 0x7E ? String.valueOf((char) cp)
                : String.format("\\u%04X", cp)));
        return sb.toString();
    }

    private static String jdbcUrl(String db) {
        return "jdbc:mysql://%s:%s/%s?%s".formatted(host, port, db, JDBC_OPTIONS);
    }

    private static ConfigurableApplicationContext startApp() throws IOException {
        Path work = Files.createDirectories(Path.of("build", "mysql-verify-loginid"));
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("SPRING_DATASOURCE_URL", jdbcUrl(database));
        props.put("SPRING_DATASOURCE_USERNAME", "root");
        props.put("SPRING_DATASOURCE_PASSWORD", rootPassword);
        props.put("SPRING_DATA_REDIS_HOST", System.getProperty("verify.redis.host", "127.0.0.1"));
        props.put("SPRING_DATA_REDIS_PORT", System.getProperty("verify.redis.port"));
        props.put("SPRING_DATA_REDIS_PASSWORD", System.getProperty("verify.redis.password"));
        props.put("JWT_SECRET", "dmVyaWZ5LW9ubHktand0LXNlY3JldC1rZXktMzItYnl0ZXMhIQ==");
        props.put("HAMALOG_ENCRYPTION_KEY", "dmVyaWZ5LW9ubHktZW5jcnlwdGlvbi1rZXktMzJieXQ=");
        props.put("FILE_UPLOAD_DIR", work.resolve("uploads").toAbsolutePath().toString());
        props.put("LOG_DIR", work.resolve("logs").toAbsolutePath().toString());
        props.put("server.port", "0");
        String[] args = props.entrySet().stream()
                .map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        return new SpringApplicationBuilder(HamalogApplication.class).profiles("prod").run(args);
    }
}
