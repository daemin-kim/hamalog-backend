package com.Hamalog.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.function.Supplier;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 기동 시 DB 시각과 JVM 시각이 같은 시간대인지 확인한다 (웹 서버가 요청을 받기 전).
 *
 * <p>JDBC URL 의 시간대(예: 예전 {@code serverTimezone=UTC})가 JVM 기본 시간대({@link ServiceTimeZone})와 다르면
 * MySQL Connector/J 가 모든 DATETIME 을 시차만큼 옮겨 저장·조회한다. 앱 안에서는 왕복이 맞아 보여도 DB 의 값과
 * DB 함수(NOW·DATE)·백업·통계가 전부 밀린다. 그 상태로 운영 데이터가 쌓이지 않도록 30분 이상 차이 나면 기동을 멈춘다.
 *
 * <p>비교는 주입된 Clock(테스트는 고정 시각)이 아니라 실제 JVM 시각으로 한다.
 */
@Component
@Slf4j
public class DatabaseTimeZoneVerifier implements SmartInitializingSingleton {

    /** 이보다 크게 어긋나면 시간대 설정 오류로 본다 (단순 시계 오차가 아니라 시차) */
    static final Duration MAX_SKEW = Duration.ofMinutes(30);

    private final DataSource dataSource;
    private final boolean enabled;
    private final Supplier<LocalDateTime> jvmNow;

    @Autowired
    public DatabaseTimeZoneVerifier(
            DataSource dataSource,
            @Value("${hamalog.database.verify-time-zone:true}") boolean enabled) {
        this(dataSource, enabled, LocalDateTime::now);
    }

    DatabaseTimeZoneVerifier(DataSource dataSource, boolean enabled, Supplier<LocalDateTime> jvmNow) {
        this.dataSource = dataSource;
        this.enabled = enabled;
        this.jvmNow = jvmNow;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (enabled) {
            verify();
        }
    }

    /**
     * @throws IllegalStateException DB 시각과 JVM 시각이 30분 이상 다를 때
     */
    void verify() {
        LocalDateTime dbNow = readDatabaseNow();
        LocalDateTime now = jvmNow.get();
        Duration skew = Duration.between(now, dbNow);
        if (skew.abs().compareTo(MAX_SKEW) >= 0) {
            throw new IllegalStateException(String.format(
                    "DB 시각(%s)과 JVM 시각(%s)이 %d분 다릅니다. JDBC URL 의 시간대를 JVM 시간대(%s)와 맞추세요 "
                            + "(MySQL: connectionTimeZone=%s&forceConnectionTimeZoneToSession=true).",
                    dbNow, now, skew.toMinutes(), ZoneId.systemDefault(), ZoneId.systemDefault()));
        }
        log.info("DB 시간대 확인 - JVM {} 와 DB 시각 차이 {}초", ZoneId.systemDefault(), skew.toSeconds());
    }

    private LocalDateTime readDatabaseNow() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT CURRENT_TIMESTAMP")) {
            rs.next();
            Timestamp timestamp = rs.getTimestamp(1);
            return timestamp.toLocalDateTime();
        } catch (SQLException e) {
            throw new IllegalStateException("DB 현재 시각을 읽지 못했습니다.", e);
        }
    }
}
