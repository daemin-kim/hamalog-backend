-- V9: 수면 기록 (G13)
-- MySQL 8.0
-- 기록 날짜 = 기상 시각이 속한 날 (UX 결정 D14), 회원·날짜당 1건

CREATE TABLE IF NOT EXISTS sleep_record (
    sleep_record_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    record_date DATE NOT NULL COMMENT '기록 날짜 = 기상 날짜',
    sleep_at DATETIME(6) NOT NULL COMMENT '취침 시각',
    wake_at DATETIME(6) NOT NULL COMMENT '기상 시각',
    duration_minutes INT NOT NULL COMMENT '수면 시간(분) = wake_at - sleep_at',
    refreshed BOOLEAN NULL COMMENT '개운했나요? (NULL = 선택 안 함)',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT NULL DEFAULT 0,
    CONSTRAINT uk_sleep_record_member_date UNIQUE (member_id, record_date),
    CONSTRAINT fk_sleep_record_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='수면 기록';
