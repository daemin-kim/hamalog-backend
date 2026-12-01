package com.Hamalog.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.HamalogApplication;
import com.Hamalog.common.time.ShiftableClock;
import com.Hamalog.controller.dev.DevClockController;
import com.Hamalog.domain.hama.AvatarSlot;
import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.security.encryption.EncryptionKeyMismatchException;
import com.Hamalog.service.auth.MemberDataPurgeService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 MySQL 8 에서 Flyway 마이그레이션(V1..최신)과 JPA 엔티티 매핑을 검증한다.
 *
 * <p>scripts/verify-mysql-migrations.sh 가 MySQL·Redis 컨테이너를 띄우고 {@code ./gradlew mysqlMigrationTest} 로 실행한다
 * (일반 {@code ./gradlew test} 에는 포함되지 않는 별도 소스셋). 순서대로:
 * <ol>
 *   <li>빈 스키마에 prod 프로파일로 앱을 띄운다 → Flyway 가 전 버전을 적용하고 Hibernate 가 ddl-auto=validate 로 검증.
 *       시더·health·가입→로그인→기록 몇 개→회원 데이터 삭제까지 실제로 돌려 본다.</li>
 *   <li>다른 빈 스키마에 Hibernate 가 직접 만든 스키마(ddl-auto=create)와 Flyway 스키마를 비교한다.
 *       validate 가 잡지 못하는 차이(엔티티가 모르는 NOT NULL 컬럼, 엔티티가 선언한 유니크 제약 누락 등)를 실패로 본다.</li>
 *   <li>E2E 테스트를 MySQL 에서 돌릴 스키마({@code <db>_e2e})를 Flyway 로 만든다 (mysqlE2eTest 단계용).</li>
 * </ol>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MySqlMigrationVerificationTest {

    private static final String USER_AGENT = "hamalog-migration-verify/1.0";
    private static final Pattern MIGRATION_FILE = Pattern.compile("V(\\d+)__.+\\.sql");
    private static final Pattern DEPLOY_JDBC_URL = Pattern.compile("SPRING_DATASOURCE_URL: jdbc:mysql://[^?\\s]+\\?(\\S+)");
    private static final String RAW_DATETIME = "%Y-%m-%d %H:%i:%s";
    /** startApp 의 HAMALOG_ENCRYPTION_KEY 지문 - 셸에서 printf %s "$KEY" | sha256sum | cut -c1-16 (backup.sh 와 같은 계산) */
    private static final String VERIFY_KEY_FINGERPRINT = "c063c1934920a04f";
    /** Base64("verify-other-encryption-key-32by") - 검증 전용 다른 키 */
    private static final String OTHER_ENCRYPTION_KEY = "dmVyaWZ5LW90aGVyLWVuY3J5cHRpb24ta2V5LTMyYnk=";
    private static final String OTHER_KEY_FINGERPRINT = "1828352d15b4adf1";
    /** 1x1 PNG (약 사진 업로드용) */
    private static final byte[] PNG_1X1 = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    private static String host;
    private static String port;
    private static String database;
    private static String appUser;
    private static String appPassword;
    private static String rootPassword;
    private static String redisHost;
    private static String redisPort;
    private static String redisPassword;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void readConnectionInfo() {
        port = System.getProperty("verify.mysql.port");
        assertThat(port)
                .as("scripts/verify-mysql-migrations.sh 로 실행하세요 (컨테이너 접속 정보가 -Pverify.* 로 넘어와야 합니다)")
                .isNotBlank();
        host = System.getProperty("verify.mysql.host", "127.0.0.1");
        database = System.getProperty("verify.mysql.database", "hamalog");
        appUser = System.getProperty("verify.mysql.user", "hamalog");
        appPassword = System.getProperty("verify.mysql.password");
        rootPassword = System.getProperty("verify.mysql.root-password");
        redisHost = System.getProperty("verify.redis.host", "127.0.0.1");
        redisPort = System.getProperty("verify.redis.port");
        redisPassword = System.getProperty("verify.redis.password");
        // HamalogApplication.main 과 같게 (운영 컨테이너도 TZ=Asia/Seoul)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
    }

    @Test
    @Order(1)
    @DisplayName("빈 스키마에 Flyway 전 버전 적용 → prod 프로파일 + ddl-auto=validate 로 기동, 시더·health·쓰기·삭제 동작")
    void flywayMigratesEmptySchemaAndAppRunsOnIt() throws Exception {
        assertThat(tableNames(database)).as("검증 시작 시 %s 스키마는 비어 있어야 한다", database).isEmpty();
        TreeMap<Integer, String> migrations = migrationFiles();

        // 운영과 같은 조건: 앱 계정(root 아님)으로 Flyway 실행
        try (ConfigurableApplicationContext ctx = startApp("prod", jdbcUrl(database), appUser, appPassword, Map.of())) {
            assertThat(ctx.getEnvironment().getActiveProfiles()).containsExactly("prod");
            assertThat(ctx.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(ctx.getEnvironment().getProperty("spring.flyway.enabled")).isEqualTo("true");
            // 로컬 개발 시계(/dev/clock)는 local 프로필 전용 - 운영 Clock 은 시스템 시계
            assertThat(ctx.getBeanNamesForType(ShiftableClock.class)).as("운영에 옮길 수 있는 시계가 있다").isEmpty();
            assertThat(ctx.getBeanNamesForType(DevClockController.class)).as("운영에 /dev/clock 이 있다").isEmpty();

            JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
            List<Map<String, Object>> history = jdbc.queryForList(
                    "SELECT version, script, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
            assertThat(history).as("적용된 마이그레이션 수").hasSize(migrations.size());
            assertThat(history).as("실패한 마이그레이션 없음")
                    .allSatisfy(row -> assertThat(String.valueOf(row.get("success"))).isIn("1", "true"));
            assertThat(history.get(history.size() - 1).get("version"))
                    .as("마지막 적용 버전").hasToString(String.valueOf(migrations.lastKey()));
            System.out.printf("[verify] Flyway 적용: V%d..V%d (%d개)%n",
                    migrations.firstKey(), migrations.lastKey(), history.size());

            // 시드 + 기동 시 시더(SideEffectMasterDataInitializer, HamaCatalogInitializer)
            assertThat(count(jdbc, "SELECT COUNT(*) FROM side_effect WHERE type = 'SYSTEM'"))
                    .isEqualTo(SystemSideEffect.values().length);
            // 아이템 수는 items.json 에 따라 바뀌므로 슬롯마다 기본 아이템이 하나씩 있는지만 본다
            assertThat(count(jdbc, "SELECT COUNT(*) FROM avatar_item")).isPositive();
            assertThat(count(jdbc, "SELECT COUNT(DISTINCT slot) FROM avatar_item WHERE is_default = TRUE"))
                    .isEqualTo(AvatarSlot.values().length);
            assertThat(count(jdbc, "SELECT COUNT(*) FROM mission_definition")).isEqualTo(MissionCode.values().length);

            int httpPort = ((WebServerApplicationContext) ctx).getWebServer().getPort();
            HttpResponse<String> health = send(httpPort, "GET", "/actuator/health", null, null);
            assertThat(health.statusCode()).isEqualTo(200);
            assertThat(health.body()).contains("\"status\":\"UP\"");

            long memberId = smokeFlow(httpPort, ctx.getEnvironment().getRequiredProperty("hamalog.terms.version"));
            assertDatetimeStoredAsIs(jdbc, memberId);
            // 암호문 길이 = 4 × ceil((한글 3바이트 × 글자 수 + 28) / 3)
            assertThat(jdbc.queryForObject("SELECT MAX(CHAR_LENGTH(template_answer1)) FROM mood_diary WHERE member_id = ?",
                    Integer.class, memberId)).isEqualTo(2040);
            assertThat(jdbc.queryForObject("SELECT MAX(CHAR_LENGTH(free_content)) FROM mood_diary WHERE member_id = ?",
                    Integer.class, memberId)).isEqualTo(6040);
            assertThat(ctx.getBean(MemberDataPurgeService.class).purge(memberId)).isTrue();
            assertThat(count(jdbc, "SELECT COUNT(*) FROM member WHERE member_id = " + memberId)).isZero();
        }

        // 다시 띄워도 (마이그레이션 없음) 그대로 기동된다 - 운영 재시작과 같은 상황
        try (ConfigurableApplicationContext ctx = startApp("prod", jdbcUrl(database), appUser, appPassword, Map.of())) {
            JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
            assertThat(count(jdbc, "SELECT COUNT(*) FROM flyway_schema_history WHERE version IS NOT NULL"))
                    .isEqualTo(migrations.size());
        }
    }

    @Test
    @Order(2)
    @DisplayName("Flyway 스키마가 Hibernate 가 만드는 스키마와 맞는다 (validate 가 못 잡는 차이 포함)")
    void flywaySchemaMatchesHibernateSchema() throws Exception {
        String hbm = database + "_hbm";
        recreateDatabase(hbm);
        Map<String, Object> createOnly = Map.of(
                "spring.flyway.enabled", "false",
                "spring.jpa.hibernate.ddl-auto", "create");
        try (ConfigurableApplicationContext ignored = startApp("prod", jdbcUrl(hbm), "root", rootPassword, createOnly)) {
            // 기동(= 스키마 생성)만 확인
        }

        SchemaSnapshot flyway = SchemaSnapshot.read(rootConnection(), database);
        SchemaSnapshot hibernate = SchemaSnapshot.read(rootConnection(), hbm);
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        compare(flyway, hibernate, errors, warnings);

        System.out.println("[verify] 스키마 비교 경고 " + warnings.size() + "건 (동작에는 문제 없음, 참고용)");
        warnings.forEach(w -> System.out.println("  - " + w));
        assertThat(errors).as("Flyway 스키마와 엔티티의 차이 (고쳐야 함)").isEmpty();
    }

    @Test
    @Order(3)
    @DisplayName("E2E 단계용 스키마를 Flyway 로 만든다")
    void prepareSchemaForE2eTests() throws Exception {
        String e2e = database + "_e2e";
        recreateDatabase(e2e);
        var result = Flyway.configure()
                .dataSource(jdbcUrl(e2e), "root", rootPassword)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(migrationFiles().size());
    }

    @Test
    @Order(4)
    @DisplayName("운영 JDBC 시간대 옵션은 DATETIME 을 그대로 저장한다 (예전 serverTimezone=UTC 는 9시간 밀렸다)")
    void deployJdbcOptionsKeepDatetimeAsIs() throws Exception {
        String db = database + "_tz";
        recreateDatabase(db);
        String deployOptions = deployJdbcOptions();
        assertThat(deployOptions).contains("connectionTimeZone=Asia/Seoul", "forceConnectionTimeZoneToSession=true")
                .doesNotContain("serverTimezone");
        LocalDateTime value = LocalDateTime.of(2026, 11, 29, 21, 30, 15);

        try (Connection deploy = DriverManager.getConnection(jdbcUrl(db, deployOptions), "root", rootPassword);
             Connection utc = DriverManager.getConnection(
                     jdbcUrl(db, "sslMode=REQUIRED&characterEncoding=UTF-8&serverTimezone=UTC"), "root", rootPassword)) {
            try (Statement s = deploy.createStatement()) {
                s.execute("CREATE TABLE tz_probe (id INT PRIMARY KEY, at DATETIME(6) NOT NULL)");
            }
            insertProbe(deploy, 1, value);
            insertProbe(utc, 2, value);

            Map<Integer, String> raw = new TreeMap<>();
            try (Statement s = deploy.createStatement();
                 ResultSet rs = s.executeQuery("SELECT id, DATE_FORMAT(at, '" + RAW_DATETIME + "') FROM tz_probe")) {
                while (rs.next()) {
                    raw.put(rs.getInt(1), rs.getString(2));
                }
            }
            assertThat(raw.get(1)).as("운영 옵션: DB 에 쓴 값 그대로").isEqualTo("2026-11-29 21:30:15");
            assertThat(raw.get(2)).as("serverTimezone=UTC: 9시간 이른 값으로 저장 (예전 버그)").isEqualTo("2026-11-29 12:30:15");

            try (var ps = deploy.prepareStatement("SELECT at FROM tz_probe WHERE id = 1");
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertThat(rs.getTimestamp(1).toLocalDateTime()).as("운영 옵션 왕복").isEqualTo(value);
            }
            try (Statement s = deploy.createStatement();
                 ResultSet rs = s.executeQuery("SELECT @@session.time_zone")) {
                rs.next();
                assertThat(rs.getString(1)).as("세션 시간대도 같게 (NOW() 가 앱 시각과 같음)").isEqualTo("Asia/Seoul");
            }
        }
    }

    @Test
    @Order(6)
    @DisplayName("V26: 직접 입력 증상 이름은 서로 다른 이모지를 구분하고, 같은 이름(대소문자 무시)은 회원별 유니크")
    void symptomNameCollation() throws Exception {
        String db = database + "_v26";
        recreateDatabase(db);
        Flyway.configure().dataSource(jdbcUrl(db), "root", rootPassword).locations("classpath:db/migration")
                .load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                jdbcUrl(db), "root", rootPassword));
        jdbc.update("INSERT INTO member (login_id, password, nickname) VALUES ('v26@hamalog.test', 'x', '증상')");
        long memberId = count(jdbc, "SELECT member_id FROM member WHERE login_id = 'v26@hamalog.test'");
        String insert = "INSERT INTO side_effect (type, name, sort_order, member_id, created_at, version) "
                + "VALUES ('CUSTOM', ?, 0, ?, NOW(6), 0)";

        jdbc.update(insert, "😀", memberId);
        jdbc.update(insert, "🌿", memberId);
        jdbc.update(insert, "Ache", memberId);

        assertThat(count(jdbc, "SELECT COUNT(*) FROM side_effect WHERE member_id = " + memberId)).isEqualTo(3);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(insert, "ache", memberId))
                .as("같은 이름(대소문자 무시)은 회원별 유니크").isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'side_effect' AND COLUMN_NAME = 'name'", String.class, db))
                .isEqualTo("utf8mb4_0900_ai_ci");
    }

    @Test
    @Order(5)
    @DisplayName("V23: 고아 그룹 정리·같은 이름 그룹 이름 바꾸기·NOT NULL·FK·회원별 이름 유니크, V24: 겹치는 인덱스 없음")
    void groupIntegrityAndIndexes() throws Exception {
        String db = database + "_v23";
        recreateDatabase(db);
        Flyway.configure().dataSource(jdbcUrl(db), "root", rootPassword).locations("classpath:db/migration")
                .target("22").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                jdbcUrl(db), "root", rootPassword));
        jdbc.update("INSERT INTO member (login_id, password, nickname) VALUES ('v23@hamalog.test', 'x', '그룹')");
        long memberId = count(jdbc, "SELECT member_id FROM member WHERE login_id = 'v23@hamalog.test'");
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (?, '영양제', 'BLUE')", memberId);
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (?, '영양제', 'RED')", memberId);
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (?, '💊', 'RED')", memberId);
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (?, '🌿', 'RED')", memberId);
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (NULL, '고아', 'RED')");
        jdbc.update("INSERT INTO medication_schedule_group (member_id, name, color) VALUES (999999, '없는 회원', 'RED')");

        Flyway.configure().dataSource(jdbcUrl(db), "root", rootPassword).locations("classpath:db/migration")
                .load().migrate();

        assertThat(jdbc.queryForList("SELECT name FROM medication_schedule_group ORDER BY medication_schedule_group_id",
                String.class)).as("고아 2개 삭제, 두 번째 '영양제' 는 이름 뒤에 ID, 서로 다른 이모지는 그대로")
                .hasSize(4)
                .first().isEqualTo("영양제");
        assertThat(count(jdbc, "SELECT COUNT(*) FROM medication_schedule_group WHERE name LIKE '영양제 (%)'")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'medication_schedule_group' AND COLUMN_NAME = 'member_id'", String.class, db))
                .isEqualTo("NO");
        assertThat(count(jdbc, "SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = '"
                + db + "' AND CONSTRAINT_NAME = 'fk_medication_schedule_group_member' AND DELETE_RULE = 'CASCADE'"))
                .isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO medication_schedule_group (member_id, name, color) VALUES (?, '영양제', 'RED')", memberId))
                .as("회원별 이름 유니크").isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        assertThat(count(jdbc, "SELECT COUNT(*) FROM medication_schedule_group")).as("회원 삭제 시 그룹도 삭제").isZero();

        // V24: 새 인덱스, UNIQUE 와 겹치거나 앞부분이 같은 인덱스가 없다
        assertThat(indexColumns(jdbc, db, "medication_record", "idx_medication_record_schedule_date"))
                .isEqualTo("medication_schedule_id,scheduled_date");
        assertThat(indexColumns(jdbc, db, "login_history", "idx_login_history_member_login_time"))
                .isEqualTo("member_id,login_time");
        assertThat(indexColumns(jdbc, db, "medication_schedule_group", "idx_medication_schedule_group_member_created"))
                .isEqualTo("member_id,created_at");
        List<Map<String, Object>> redundant = jdbc.queryForList(
                "SELECT table_name, redundant_index_name, dominant_index_name FROM sys.schema_redundant_indexes "
                        + "WHERE table_schema = ? AND redundant_index_name <> 'PRIMARY'", db);
        System.out.println("[verify] 겹치는 인덱스: " + redundant);
        assertThat(redundant).as("UNIQUE·다른 인덱스와 겹치는 인덱스").isEmpty();
        assertThat(jdbc.queryForObject("SELECT DATETIME_PRECISION FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'member_consent' AND COLUMN_NAME = 'sensitive_info_agreed_at'", Integer.class, db))
                .isEqualTo(6);
    }

    @Test
    @Order(7)
    @DisplayName("V36: 스케줄을 만든 날 추가한 시각만 effective_from NULL (그날 시각 수정이 섞이면 그대로), 멱등 키는 대소문자 구분")
    void initialTimesFromStartAndCaseSensitiveKeys() throws Exception {
        String db = database + "_v36";
        recreateDatabase(db);
        Flyway.configure().dataSource(jdbcUrl(db), "root", rootPassword).locations("classpath:db/migration")
                .target("35").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                jdbcUrl(db), "root", rootPassword));
        jdbc.update("INSERT INTO member (login_id, password, nickname) VALUES ('v36@hamalog.test', 'x', '시각')");
        long memberId = count(jdbc, "SELECT member_id FROM member WHERE login_id = 'v36@hamalog.test'");
        String schedule = "INSERT INTO medication_schedule (member_id, name, start_of_ad, prescription_days, per_day, "
                + "alarm_type, created_at) VALUES (?, ?, ?, 30, 2, 'SOUND', ?)";
        String time = "INSERT INTO medication_time (medication_schedule_id, take_time, effective_from, created_at, deleted_at) "
                + "VALUES (?, ?, ?, ?, ?)";
        // A: 11-20 10:00 등록, 시작일 11-20
        jdbc.update(schedule, memberId, "A", "2026-11-20", "2026-11-20 10:00:00");
        long a = count(jdbc, "SELECT MAX(medication_schedule_id) FROM medication_schedule");
        jdbc.update(time, a, "08:00:00", "2026-11-20", "2026-11-20 10:05:00", null);   // 만든 날 → NULL
        jdbc.update(time, a, "20:00:00", "2026-11-21", "2026-11-21 09:00:00", null);   // 다음 날 추가 → 그대로
        jdbc.update(time, a, "22:00:00", "2026-11-20", "2026-11-21 02:00:00", null);   // 04:00 전 = 만든 날 → NULL
        // B: 그 뒤 시작일을 바꾼 스케줄 (적용일 ≠ 지금 시작일) → 그대로
        jdbc.update(schedule, memberId, "B", "2026-11-25", "2026-11-20 10:00:00");
        long b = count(jdbc, "SELECT MAX(medication_schedule_id) FROM medication_schedule");
        jdbc.update(time, b, "08:00:00", "2026-11-20", "2026-11-20 10:05:00", null);
        // C: 만든 날 시각 수정 (옛 시각 그날 04:00 에 끝, 새 시각 그날부터) → 옛 시각만 NULL, 새 시각은 그대로
        jdbc.update(schedule, memberId, "C", "2026-11-20", "2026-11-20 10:00:00");
        long c = count(jdbc, "SELECT MAX(medication_schedule_id) FROM medication_schedule");
        jdbc.update(time, c, "08:00:00", "2026-11-20", "2026-11-20 10:05:00", "2026-11-20 04:00:00");
        jdbc.update(time, c, "09:00:00", "2026-11-20", "2026-11-20 10:10:00", null);
        // D: 등록 시각을 모르는 예전 스케줄 → 그대로
        jdbc.update(schedule, memberId, "D", "2026-11-20", null);
        long d = count(jdbc, "SELECT MAX(medication_schedule_id) FROM medication_schedule");
        jdbc.update(time, d, "08:00:00", "2026-11-20", "2026-11-20 10:05:00", null);

        Flyway.configure().dataSource(jdbcUrl(db), "root", rootPassword).locations("classpath:db/migration")
                .load().migrate();

        String effective = "SELECT IFNULL(DATE_FORMAT(effective_from, '%Y-%m-%d'), 'NULL') FROM medication_time "
                + "WHERE medication_schedule_id = ? ORDER BY medication_time_id";
        assertThat(jdbc.queryForList(effective, String.class, a)).containsExactly("NULL", "2026-11-21", "NULL");
        assertThat(jdbc.queryForList(effective, String.class, b)).containsExactly("2026-11-20");
        assertThat(jdbc.queryForList(effective, String.class, c)).containsExactly("NULL", "2026-11-20");
        assertThat(jdbc.queryForList(effective, String.class, d)).containsExactly("2026-11-20");

        // 멱등 키: 대소문자만 다른 키는 다른 키 (예전 utf8mb4_unicode_ci 는 유니크 위반)
        String purchase = "INSERT INTO purchase (member_id, idempotency_key, item_ids, total_price, balance_after, created_at) "
                + "VALUES (?, ?, '1', 10, 0, NOW(6))";
        jdbc.update(purchase, memberId, "Key-A");
        jdbc.update(purchase, memberId, "key-a");
        assertThat(count(jdbc, "SELECT COUNT(*) FROM purchase WHERE idempotency_key = 'Key-A'")).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(purchase, memberId, "Key-A"))
                .as("같은 키는 여전히 유니크").isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        for (String table : List.of("purchase", "coin_ledger")) {
            assertThat(jdbc.queryForObject("SELECT COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                    + "AND TABLE_NAME = ? AND COLUMN_NAME = 'idempotency_key'", String.class, db, table))
                    .as(table).isEqualTo("utf8mb4_bin");
        }
        assertThat(jdbc.queryForObject("SELECT COLUMN_COMMENT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'coin_ledger' AND COLUMN_NAME = 'idempotency_key'", String.class, db))
                .as("컬럼 설명 유지").contains("MISSION:");
    }

    @Test
    @Order(8)
    @DisplayName("V37 암호화 키 지문: 첫 기동이 기록(백업 덤프 머리줄과 같은 계산), 다른 키면 기동 실패, 지문 없는 예전 DB 는 회원·마음일기 암호문으로 막음, accept-key-change 로만 바꿈")
    void encryptionKeyFingerprintStopsStartupWithAnotherKey() throws Exception {
        String db = database + "_key";
        recreateDatabase(db);
        String fingerprintSql = "SELECT setting_value FROM app_setting WHERE setting_key = 'encryption.key-fingerprint'";
        try (ConfigurableApplicationContext ctx = startApp("prod", jdbcUrl(db), "root", rootPassword, Map.of())) {
            JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
            assertThat(jdbc.queryForObject(fingerprintSql, String.class))
                    .as("backup.sh 와 같은 지문").isEqualTo(VERIFY_KEY_FINGERPRINT);
            Member member = ctx.getBean(MemberRepository.class).save(Member.builder()
                    .loginId("key-" + System.nanoTime() + "@hamalog.test").password("x").name("키").nickName("키")
                    .phoneNumber("01012345678").createdAt(LocalDateTime.now()).build());
            // 마음일기 본문은 TEXT - 지문이 없을 때 표본으로 읽는다 (EncryptedValueSampleRepository, MySQL TEXT·H2 CLOB 같은 SQL)
            ctx.getBean(com.Hamalog.repository.diary.MoodDiaryRepository.class).save(com.Hamalog.domain.diary.MoodDiary.builder()
                    .member(member).diaryDate(java.time.LocalDate.of(2026, 11, 30))
                    .moodType(com.Hamalog.domain.diary.MoodType.HAPPY).diaryType(com.Hamalog.domain.diary.DiaryType.FREE_FORM)
                    .freeContent("키 확인용 일기").build());
        }
        JdbcTemplate root = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                jdbcUrl(db), "root", rootPassword));
        assertThat(root.queryForObject("SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? "
                + "AND TABLE_NAME = 'app_setting' AND COLUMN_NAME = 'updated_at'", String.class, db)).isEqualTo("datetime(6)");

        Map<String, Object> otherKey = Map.of("HAMALOG_ENCRYPTION_KEY", OTHER_ENCRYPTION_KEY);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startApp("prod", jdbcUrl(db), "root", rootPassword, otherKey))
                .satisfies(e -> {
                    EncryptionKeyMismatchException mismatch = keyMismatch(e);
                    assertThat(mismatch.getReason()).isEqualTo(EncryptionKeyMismatchException.Reason.FINGERPRINT_DIFFERS);
                    assertThat(mismatch.getStoredFingerprint()).isEqualTo(VERIFY_KEY_FINGERPRINT);
                    assertThat(mismatch.getCurrentFingerprint()).isEqualTo(OTHER_KEY_FINGERPRINT);
                });

        // 지문을 기록하기 전(V37 전)에 만든 덤프를 다른 키로 복원한 상태: 행이 없다 → 회원 휴대폰 암호문이 안 풀려 멈춘다
        root.update("DELETE FROM app_setting");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startApp("prod", jdbcUrl(db), "root", rootPassword, otherKey))
                .satisfies(e -> assertThat(keyMismatch(e).getReason())
                        .isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE));
        assertThat(root.queryForList(fingerprintSql, String.class)).as("기록하지 않았다").isEmpty();
        // 회원 암호문이 없어도(카카오·Apple 가입만) 마음일기 본문(TEXT)으로 막는다 - 예전에는 회원 테이블만 봐서 다른 키로 떴다 (리뷰 M2)
        root.update("UPDATE member SET phone_number = NULL, birthday = NULL, apple_refresh_token = NULL");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startApp("prod", jdbcUrl(db), "root", rootPassword, otherKey))
                .satisfies(e -> assertThat(keyMismatch(e).getReason())
                        .isEqualTo(EncryptionKeyMismatchException.Reason.EXISTING_DATA_UNREADABLE));
        assertThat(root.queryForList(fingerprintSql, String.class)).as("기록하지 않았다").isEmpty();

        Map<String, Object> acceptChange = Map.of(
                "HAMALOG_ENCRYPTION_KEY", OTHER_ENCRYPTION_KEY, "HAMALOG_ENCRYPTION_ACCEPT_KEY_CHANGE", "true");
        try (ConfigurableApplicationContext ignored = startApp("prod", jdbcUrl(db), "root", rootPassword, acceptChange)) {
            assertThat(root.queryForObject(fingerprintSql, String.class)).isEqualTo(OTHER_KEY_FINGERPRINT);
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startApp("prod", jdbcUrl(db), "root", rootPassword, Map.of()))
                .as("이제는 예전 키가 다른 키").satisfies(e -> assertThat(keyMismatch(e).getStoredFingerprint())
                        .isEqualTo(OTHER_KEY_FINGERPRINT));
    }

    private static EncryptionKeyMismatchException keyMismatch(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof EncryptionKeyMismatchException e) {
                return e;
            }
        }
        throw new AssertionError("기동 실패 원인이 EncryptionKeyMismatchException 이 아니다", failure);
    }

    private static String indexColumns(JdbcTemplate jdbc, String db, String table, String index) {
        return jdbc.queryForObject("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND INDEX_NAME = ?", String.class, db, table, index);
    }

    private static void insertProbe(Connection connection, int id, LocalDateTime value) throws SQLException {
        try (var ps = connection.prepareStatement("INSERT INTO tz_probe (id, at) VALUES (?, ?)")) {
            ps.setInt(1, id);
            ps.setTimestamp(2, Timestamp.valueOf(value));
            ps.executeUpdate();
        }
    }

    /**
     * 앱(Hibernate)이 저장한 LocalDateTime 이 DB 에 시차 없이 그대로 들어갔는지 - 수면 기록 요청 값과 DB 원본 값 비교
     */
    private static void assertDatetimeStoredAsIs(JdbcTemplate jdbc, long memberId) {
        LocalDate today = LocalDate.now();
        Map<String, Object> raw = jdbc.queryForMap(
                "SELECT DATE_FORMAT(sleep_at, '" + RAW_DATETIME + "') AS sleep_at, "
                        + "DATE_FORMAT(wake_at, '" + RAW_DATETIME + "') AS wake_at, "
                        + "DATE_FORMAT(created_at, '" + RAW_DATETIME + "') AS created_at "
                        + "FROM sleep_record WHERE member_id = ?", memberId);
        assertThat(raw.get("sleep_at")).hasToString(today.minusDays(2) + " 23:40:00");
        assertThat(raw.get("wake_at")).hasToString(today.minusDays(1) + " 07:30:00");
        LocalDateTime createdAt = LocalDateTime.parse(String.valueOf(raw.get("created_at")).replace(' ', 'T'));
        assertThat(Duration.between(createdAt, LocalDateTime.now()).abs())
                .as("서버가 찍은 시각(created_at)도 JVM 시각 그대로 - 9시간 밀리지 않음").isLessThan(Duration.ofMinutes(5));
    }

    // ===== 가입 → 로그인 → 기록 몇 개 (prod 필터: 봇 차단·CSRF·레이트 리밋 통과 포함) =====

    private long smokeFlow(int httpPort, String termsVersion) throws Exception {
        String loginId = "verify-" + System.nanoTime() + "@hamalog.test";
        String password = "Hamalog123!";
        String signup = """
                {"loginId":"%s","password":"%s","name":"검증","nickName":"검증하마","phoneNumber":"01012345678",
                 "birth":"1990-01-01",
                 "agreements":{"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,"sensitiveInfo":true},
                               "optional":{"nightNotification":true,"marketing":false,"marketingThirdParty":false},
                               "version":"%s"}}
                """.formatted(loginId, password, termsVersion);
        expect2xx(send(httpPort, "POST", "/auth/signup", signup, null), "회원가입");

        HttpResponse<String> login = send(httpPort, "POST", "/auth/login",
                "{\"loginId\":\"%s\",\"password\":\"%s\"}".formatted(loginId, password), null);
        expect2xx(login, "로그인");
        JsonNode loginBody = json.readTree(login.body());
        String token = loginBody.get("access_token").asString();
        long memberId = loginBody.get("member_id").asLong();
        assertThat(loginBody.get("terms_consent_required").asBoolean()).isFalse();

        LocalDate today = LocalDate.now();
        // 그저께 밤 → 어제 아침: 몇 시에 돌려도 지난 수면 (오늘 07:30 이면 00~07시 실행에서 '아직 오지 않은 날' 400)
        expect2xx(send(httpPort, "POST", "/sleep-record",
                "{\"sleepAt\":\"%sT23:40\",\"wakeAt\":\"%sT07:30\",\"refreshed\":true}"
                        .formatted(today.minusDays(2), today.minusDays(1)), token), "수면 기록");
        // 암호화하면 길어지는 일기 본문: 한글 최대 길이 (V22 전에는 VARCHAR 를 넘어 500)
        String answer = "가".repeat(500);
        String content = "나".repeat(1500);
        expect2xx(send(httpPort, "POST", "/mood-diary", json.writeValueAsString(Map.of(
                "memberId", memberId, "diaryDate", today.minusDays(1).toString(), "moodType", "SAD",
                "diaryType", "TEMPLATE", "templateAnswer1", answer, "templateAnswer2", answer,
                "templateAnswer3", answer, "templateAnswer4", answer)), token), "템플릿 일기 (한글 500자 × 4)");
        HttpResponse<String> freeDiary = send(httpPort, "POST", "/mood-diary", json.writeValueAsString(Map.of(
                "memberId", memberId, "diaryDate", today.minusDays(2).toString(), "moodType", "PEACEFUL",
                "diaryType", "FREE_FORM", "freeContent", content)), token);
        expect2xx(freeDiary, "자유 일기 (한글 1500자)");
        long freeDiaryId = json.readTree(freeDiary.body()).get("moodDiaryId").asLong();
        HttpResponse<String> readBack = send(httpPort, "GET", "/mood-diary/" + freeDiaryId, null, token);
        expect2xx(readBack, "자유 일기 조회");
        assertThat(json.readTree(readBack.body()).get("freeContent").asString()).isEqualTo(content);
        expect2xx(send(httpPort, "GET", "/hama", null, token), "하마씨 화면 (지갑 생성 native query)");
        expect2xx(send(httpPort, "GET", "/notification/settings", null, token), "알림 설정 조회");
        expect2xx(send(httpPort, "PUT", "/notification/settings",
                "{\"sleepReminderEnabled\":true,\"sleepReminderTime\":\"08:30\"}", token), "알림 설정 수정");
        multipartLimits(httpPort, token, today);
        // 로컬 개발 시계는 운영에 없다 - 로그인해도 404
        for (String method : List.of("GET", "PUT", "DELETE")) {
            HttpResponse<String> devClock = send(httpPort, method, "/dev/clock",
                    "PUT".equals(method) ? "{\"offsetSeconds\":86400}" : null, token);
            assertThat(devClock.statusCode()).as("운영 %s /dev/clock → %s", method, devClock.body()).isEqualTo(404);
        }
        return memberId;
    }

    /**
     * 약 사진 multipart(data JSON + image) 를 실제 Tomcat 이 받는다 (MockMvc 는 Tomcat multipart 한도를 거치지 않는다).
     * application.properties 의 server.tomcat.max-part-count=10, max-part-header-size=1KB.
     */
    private void multipartLimits(int httpPort, String token, LocalDate today) throws Exception {
        Part data = new Part("data", null, "application/json",
                "{\"name\":\"검증약\",\"startOfAd\":\"%s\",\"prescriptionDays\":7,\"perDay\":1,\"alarmType\":\"SOUND\"}"
                        .formatted(today).getBytes(StandardCharsets.UTF_8));
        // 파일 이름이 길어 image part 헤더가 Tomcat 기본 한도(512B)를 넘는다 → 우리 한도(1KB) 안이라 통과
        String longFileName = "a".repeat(600) + ".png";
        HttpResponse<String> created = sendMultipart(httpPort, "/medication-schedule", token,
                List.of(data, new Part("image", longFileName, "image/png", PNG_1X1)));
        expect2xx(created, "약 스케줄 + 사진 (multipart 2 파트, 긴 파일 이름)");
        assertThat(json.readTree(created.body()).get("hasImage").asBoolean()).as("사진 저장").isTrue();

        // part 가 10개를 넘으면 Tomcat 이 거절한다 → Spring 이 MaxUploadSizeExceededException 으로 바꿔 413 (500 아님)
        List<Part> tooMany = new ArrayList<>(List.of(data));
        for (int i = 0; i < 10; i++) {
            tooMany.add(new Part("extra" + i, null, "text/plain", "x".getBytes(StandardCharsets.UTF_8)));
        }
        HttpResponse<String> rejected = sendMultipart(httpPort, "/medication-schedule", token, tooMany);
        assertThat(rejected.statusCode()).as("part 11개 → %s", rejected.body()).isEqualTo(413);
        assertThat(rejected.body()).contains("FILE_SIZE_EXCEEDED");
    }

    private record Part(String name, String fileName, String contentType, byte[] content) {
    }

    private HttpResponse<String> sendMultipart(int httpPort, String path, String token, List<Part> parts)
            throws IOException, InterruptedException {
        String boundary = "hamalog-verify-" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Part part : parts) {
            String disposition = "form-data; name=\"" + part.name() + "\""
                    + (part.fileName() == null ? "" : "; filename=\"" + part.fileName() + "\"");
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: " + disposition
                    + "\r\nContent-Type: " + part.contentType() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.writeBytes(part.content());
            body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + httpPort + path))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(int httpPort, String method, String path, String body, String token)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + httpPort + path))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void expect2xx(HttpResponse<String> response, String step) {
        assertThat(response.statusCode())
                .as("%s %s → %s", step, response.uri().getPath(), response.body())
                .isBetween(200, 299);
    }

    // ===== 스키마 비교 =====

    /**
     * errors: 운영에서 실제로 깨질 수 있는 차이. warnings: 참고용 (타입 표현 차이 등).
     */
    private static void compare(SchemaSnapshot flyway, SchemaSnapshot hibernate, List<String> errors, List<String> warnings) {
        List<String> precisionLoss = new ArrayList<>();
        for (String table : hibernate.tables()) {
            if (!flyway.tables().contains(table)) {
                errors.add("테이블 없음: " + table);
                continue;
            }
            Map<String, Column> fCols = flyway.columns(table);
            Map<String, Column> hCols = hibernate.columns(table);
            for (Column h : hCols.values()) {
                Column f = fCols.get(h.name());
                if (f == null) {
                    errors.add("컬럼 없음: %s.%s (엔티티 %s)".formatted(table, h.name(), h.columnType()));
                    continue;
                }
                if (h.maxLength() != null && f.maxLength() != null && f.maxLength() < h.maxLength()) {
                    warnings.add("길이가 엔티티보다 짧음: %s.%s DB %s / 엔티티 %s"
                            .formatted(table, h.name(), f.columnType(), h.columnType()));
                }
                if (f.fractionalDigits() != null && h.fractionalDigits() != null
                        && f.fractionalDigits() < h.fractionalDigits()) {
                    precisionLoss.add(table + "." + h.name());
                }
                if (!sameTypeFamily(f, h)) {
                    warnings.add("타입 다름: %s.%s DB %s / 엔티티 %s".formatted(table, h.name(), f.columnType(), h.columnType()));
                }
                if (!h.nullable() && f.nullable()) {
                    warnings.add("엔티티는 NOT NULL, DB 는 NULL 허용: %s.%s".formatted(table, h.name()));
                }
                if (h.nullable() && !f.nullable() && !f.hasDefault() && !f.autoIncrement()) {
                    warnings.add("DB 만 NOT NULL(기본값 없음), 엔티티는 null 허용: %s.%s - 앱이 null 을 넣으면 실패"
                            .formatted(table, h.name()));
                }
            }
            for (Column f : fCols.values()) {
                if (!hCols.containsKey(f.name())) {
                    if (!f.nullable() && !f.hasDefault() && !f.autoIncrement()) {
                        errors.add("엔티티가 모르는 NOT NULL(기본값 없음) 컬럼 - INSERT 실패: %s.%s %s"
                                .formatted(table, f.name(), f.columnType()));
                    } else {
                        warnings.add("엔티티가 모르는 컬럼: %s.%s %s".formatted(table, f.name(), f.columnType()));
                    }
                }
            }
            Set<String> fUniques = flyway.uniqueColumnSets(table);
            for (String unique : hibernate.uniqueColumnSets(table)) {
                if (!fUniques.contains(unique)) {
                    errors.add("엔티티가 선언한 유니크/PK 가 DB 에 없음: %s(%s)".formatted(table, unique));
                }
            }
            for (String unique : fUniques) {
                if (!hibernate.uniqueColumnSets(table).contains(unique)) {
                    warnings.add("DB 에만 있는 유니크 제약: %s(%s)".formatted(table, unique));
                }
            }
        }
        for (String table : flyway.tables()) {
            if (!hibernate.tables().contains(table) && !table.equals("flyway_schema_history")) {
                warnings.add("엔티티가 없는 테이블: " + table);
            }
        }
        if (!precisionLoss.isEmpty()) {
            // 엔티티 LocalDateTime 은 마이크로초까지 있다. 초 단위 컬럼은 소수초를 버린다 (hamalog.cnf 의 TIME_TRUNCATE_FRACTIONAL).
            // 같은 요청 안의 두 시각을 비교하는 컬럼이면 DATETIME(6) 으로 맞춰야 한다 (예: V8 side_effect_record.created_at).
            warnings.add("초 단위(소수초 없음) 시각 컬럼 %d개: %s".formatted(precisionLoss.size(), String.join(", ", precisionLoss)));
        }
    }

    private static boolean sameTypeFamily(Column f, Column h) {
        return family(f.dataType()).equals(family(h.dataType()));
    }

    private static String family(String dataType) {
        return switch (dataType) {
            case "tinyint", "bit", "boolean" -> "bool";
            // @Enumerated(STRING) 은 Hibernate 가 MySQL ENUM 으로 만들지만 validate 는 VARCHAR 도 받는다 (길이 비교는 따로 함)
            case "varchar", "char", "enum" -> "string";
            case "text", "mediumtext", "longtext", "tinytext" -> "text";
            case "datetime", "timestamp" -> "datetime";
            case "int", "integer", "smallint", "mediumint" -> "int";
            default -> dataType;
        };
    }

    record Column(String name, String dataType, String columnType, boolean nullable, Long maxLength,
                  Integer fractionalDigits, boolean hasDefault, boolean autoIncrement) {
    }

    record SchemaSnapshot(Map<String, Map<String, Column>> columnsByTable, Map<String, Set<String>> uniquesByTable) {

        static SchemaSnapshot read(Connection connection, String schema) throws SQLException {
            try (connection) {
                Map<String, Map<String, Column>> columns = new TreeMap<>();
                try (var ps = connection.prepareStatement("""
                        SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, COLUMN_TYPE, IS_NULLABLE, CHARACTER_MAXIMUM_LENGTH,
                               DATETIME_PRECISION, COLUMN_DEFAULT, EXTRA
                        FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME, ORDINAL_POSITION
                        """)) {
                    ps.setString(1, schema);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            long len = rs.getLong("CHARACTER_MAXIMUM_LENGTH");
                            Long maxLength = rs.wasNull() ? null : len;
                            int fsp = rs.getInt("DATETIME_PRECISION");
                            Integer fractionalDigits = rs.wasNull() ? null : fsp;
                            Column column = new Column(
                                    rs.getString("COLUMN_NAME"),
                                    rs.getString("DATA_TYPE"),
                                    rs.getString("COLUMN_TYPE"),
                                    "YES".equals(rs.getString("IS_NULLABLE")),
                                    maxLength,
                                    fractionalDigits,
                                    rs.getString("COLUMN_DEFAULT") != null,
                                    rs.getString("EXTRA").contains("auto_increment"));
                            columns.computeIfAbsent(rs.getString("TABLE_NAME"), t -> new LinkedHashMap<>())
                                    .put(column.name(), column);
                        }
                    }
                }
                Map<String, Set<String>> uniques = new TreeMap<>();
                try (var ps = connection.prepareStatement("""
                        SELECT TABLE_NAME, INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY COLUMN_NAME) AS cols
                        FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = ? AND NON_UNIQUE = 0
                        GROUP BY TABLE_NAME, INDEX_NAME
                        """)) {
                    ps.setString(1, schema);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            uniques.computeIfAbsent(rs.getString("TABLE_NAME"), t -> new TreeSet<>())
                                    .add(rs.getString("cols"));
                        }
                    }
                }
                return new SchemaSnapshot(columns, uniques);
            }
        }

        Set<String> tables() {
            return columnsByTable.keySet();
        }

        Map<String, Column> columns(String table) {
            return columnsByTable.getOrDefault(table, Map.of());
        }

        Set<String> uniqueColumnSets(String table) {
            return uniquesByTable.getOrDefault(table, Set.of());
        }
    }

    // ===== 공통 =====

    private ConfigurableApplicationContext startApp(String profile, String url, String user, String password,
                                                    Map<String, Object> overrides) throws IOException {
        Path work = Files.createDirectories(Path.of("build", "mysql-verify"));
        Map<String, Object> props = new LinkedHashMap<>();
        // application-prod.properties 의 필수 ${VAR} 값 (운영에서는 .env 가 채운다)
        props.put("SPRING_DATASOURCE_URL", url);
        props.put("SPRING_DATASOURCE_USERNAME", user);
        props.put("SPRING_DATASOURCE_PASSWORD", password);
        props.put("SPRING_DATA_REDIS_HOST", redisHost);
        props.put("SPRING_DATA_REDIS_PORT", redisPort);
        props.put("SPRING_DATA_REDIS_PASSWORD", redisPassword);
        props.put("JWT_SECRET", "dmVyaWZ5LW9ubHktand0LXNlY3JldC1rZXktMzItYnl0ZXMhIQ==");
        props.put("HAMALOG_ENCRYPTION_KEY", "dmVyaWZ5LW9ubHktZW5jcnlwdGlvbi1rZXktMzJieXQ=");
        props.put("FILE_UPLOAD_DIR", work.resolve("uploads").toAbsolutePath().toString());
        props.put("LOG_DIR", work.resolve("logs").toAbsolutePath().toString());
        props.put("server.port", "0");
        props.putAll(overrides);
        String[] args = props.entrySet().stream()
                .map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        return new SpringApplicationBuilder(HamalogApplication.class).profiles(profile).run(args);
    }

    private static String jdbcUrl(String db) {
        // 운영 deploy/docker-compose.yml 의 SPRING_DATASOURCE_URL 과 같은 옵션 (파일에서 읽는다)
        return jdbcUrl(db, deployJdbcOptions());
    }

    private static String jdbcUrl(String db, String options) {
        return "jdbc:mysql://%s:%s/%s?%s".formatted(host, port, db, options);
    }

    /** deploy/docker-compose.yml 의 SPRING_DATASOURCE_URL 쿼리 문자열 (예: sslMode=REQUIRED&...&connectionTimeZone=Asia/Seoul) */
    private static String deployJdbcOptions() {
        try {
            String compose = Files.readString(Path.of("deploy", "docker-compose.yml"));
            Matcher m = DEPLOY_JDBC_URL.matcher(compose);
            assertThat(m.find()).as("deploy/docker-compose.yml 에 SPRING_DATASOURCE_URL 이 있어야 한다").isTrue();
            return m.group(1);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Connection rootConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl("mysql"), "root", rootPassword);
    }

    private static void recreateDatabase(String db) throws SQLException {
        try (Connection c = rootConnection(); Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS `" + db + "`");
            s.execute("CREATE DATABASE `" + db + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
    }

    private static List<String> tableNames(String db) throws SQLException {
        try (Connection c = rootConnection();
             var ps = c.prepareStatement("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = ?")) {
            ps.setString(1, db);
            List<String> names = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
            return names;
        }
    }

    private static int count(JdbcTemplate jdbc, String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    /**
     * classpath:db/migration 의 V{n}__*.sql (버전 → 파일명)
     *
     * <p>버전 번호는 겹치지만 않으면 된다. 병렬 작업 브랜치가 번호 대역을 나눠 쓰면 빈 번호가 생길 수 있고,
     * Flyway 는 번호 순서만 본다 (적용 개수·마지막 버전은 호출한 쪽에서 확인).
     */
    private static TreeMap<Integer, String> migrationFiles() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*__*.sql");
        TreeMap<Integer, String> files = new TreeMap<>();
        Arrays.stream(resources).map(Resource::getFilename).forEach(name -> {
            Matcher m = MIGRATION_FILE.matcher(name);
            if (m.matches()) {
                String previous = files.put(Integer.parseInt(m.group(1)), name);
                assertThat(previous).as("버전 번호가 겹친다: %s / %s", previous, name).isNull();
            }
        });
        assertThat(files).isNotEmpty();
        return files;
    }
}
