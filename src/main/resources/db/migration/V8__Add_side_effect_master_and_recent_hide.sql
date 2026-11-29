-- V8: 증상(부작용) 마스터 확장 + 시스템 증상 19개 시드 + 최근 목록 숨김 (G12)
-- MySQL 8.0
--
-- 운영 스키마는 Flyway 없이 ddl-auto=update 로 이미 만들어졌을 수 있으므로
-- 컬럼·인덱스·FK 는 존재 여부를 확인하고 추가한다 (V2 와 같은 방식, 여러 번 실행해도 안전).
-- 시드도 code 유니크 키 기준으로 이미 있으면 건너뛴다. 애플리케이션 시작 시 시더
-- (SideEffectMasterDataInitializer) 가 같은 목록(SystemSideEffect)으로 이름·순서를 다시 맞춘다.

DROP PROCEDURE IF EXISTS v8_add_column_if_missing;
DROP PROCEDURE IF EXISTS v8_add_index_if_missing;
DROP PROCEDURE IF EXISTS v8_add_fk_if_missing;

DELIMITER //

CREATE PROCEDURE v8_add_column_if_missing(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(255))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column
    ) THEN
        SET @v8_ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE v8_stmt FROM @v8_ddl;
        EXECUTE v8_stmt;
        DEALLOCATE PREPARE v8_stmt;
    END IF;
END //

CREATE PROCEDURE v8_add_index_if_missing(IN p_table VARCHAR(64), IN p_index VARCHAR(64), IN p_ddl VARCHAR(500))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND INDEX_NAME = p_index
    ) THEN
        SET @v8_ddl = p_ddl;
        PREPARE v8_stmt FROM @v8_ddl;
        EXECUTE v8_stmt;
        DEALLOCATE PREPARE v8_stmt;
    END IF;
END //

-- 컬럼에 FK 가 하나도 없을 때만 추가 (Hibernate 가 임의 이름으로 만든 FK 와 중복 방지)
CREATE PROCEDURE v8_add_fk_if_missing(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_ddl VARCHAR(500))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_column
          AND REFERENCED_TABLE_NAME IS NOT NULL
    ) THEN
        SET @v8_ddl = p_ddl;
        PREPARE v8_stmt FROM @v8_ddl;
        EXECUTE v8_stmt;
        DEALLOCATE PREPARE v8_stmt;
    END IF;
END //

DELIMITER ;

-- 1. side_effect: 엔티티와 맞추기 (V1 에는 type·version 이 없었음) + 마스터 컬럼
CALL v8_add_column_if_missing('side_effect', 'type', 'VARCHAR(20) NOT NULL DEFAULT ''SYSTEM'' COMMENT ''SYSTEM / CUSTOM''');
CALL v8_add_column_if_missing('side_effect', 'code', 'VARCHAR(50) NULL COMMENT ''시스템 증상 고정 키 (사용자 정의는 NULL)''');
CALL v8_add_column_if_missing('side_effect', 'category', 'VARCHAR(20) NULL COMMENT ''EMOTION / PHYSICAL / PHYSIOLOGICAL / COGNITIVE''');
CALL v8_add_column_if_missing('side_effect', 'sort_order', 'INT NOT NULL DEFAULT 0 COMMENT ''화면 노출 순서''');
CALL v8_add_column_if_missing('side_effect', 'member_id', 'BIGINT NULL COMMENT ''사용자 정의 증상 소유 회원 (시스템 증상은 NULL)''');
CALL v8_add_column_if_missing('side_effect', 'created_at', 'DATETIME(6) NULL');
CALL v8_add_column_if_missing('side_effect', 'version', 'BIGINT NULL DEFAULT 0');

CALL v8_add_index_if_missing('side_effect', 'uk_side_effect_code',
    'ALTER TABLE side_effect ADD CONSTRAINT uk_side_effect_code UNIQUE (code)');
CALL v8_add_index_if_missing('side_effect', 'uk_side_effect_member_name',
    'ALTER TABLE side_effect ADD CONSTRAINT uk_side_effect_member_name UNIQUE (member_id, name)');
CALL v8_add_fk_if_missing('side_effect', 'member_id',
    'ALTER TABLE side_effect ADD CONSTRAINT fk_side_effect_member FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE');

-- 2. 기록 테이블도 엔티티와 맞추기 (V1 에는 degree·version 이 없었음)
CALL v8_add_column_if_missing('side_effect_side_effect_record', 'degree', 'INT NOT NULL DEFAULT 1 COMMENT ''심각도 1 약함 · 2 불편함 · 3 심각함''');
CALL v8_add_column_if_missing('side_effect_record', 'version', 'BIGINT NULL DEFAULT 0');
-- 기록 시각을 숨긴 시각(hidden_at, DATETIME(6))과 같은 정밀도로. V1 의 DATETIME(초 단위)은 MySQL 이 소수초를 반올림해
-- 숨기기 직전의 기록이 1초 뒤로 저장되고 "숨긴 뒤 다시 기록함"으로 보여 숨기기가 안 되는 일이 생긴다.
ALTER TABLE side_effect_record MODIFY COLUMN created_at DATETIME(6) NOT NULL;

-- 마음 일기도 엔티티(MoodDiary)의 @Version 컬럼이 V1 에 빠져 있었다 (Flyway 로만 만든 DB 에서 validate 실패)
CALL v8_add_column_if_missing('mood_diary', 'version', 'BIGINT NULL DEFAULT 0');

-- V1 의 side_effect_degree(이름·값 마스터)는 쓰이지 않는다. 심각도는 위 side_effect_side_effect_record.degree 에 둔다.
DROP TABLE IF EXISTS side_effect_degree;

-- 최근 14일 집계·목록 최신순 조회용
CALL v8_add_index_if_missing('side_effect_record', 'idx_side_effect_record_member_created',
    'CREATE INDEX idx_side_effect_record_member_created ON side_effect_record (member_id, created_at)');

-- 3. 최근 & MY 목록에서 숨긴 증상
CREATE TABLE IF NOT EXISTS side_effect_recent_hide (
    side_effect_recent_hide_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    side_effect_id BIGINT NOT NULL,
    hidden_at DATETIME(6) NOT NULL COMMENT '숨긴 시각 - 이후에 다시 기록하면 다시 보임',
    CONSTRAINT uk_side_effect_recent_hide_member_side_effect UNIQUE (member_id, side_effect_id),
    INDEX idx_side_effect_recent_hide_side_effect (side_effect_id),
    CONSTRAINT fk_side_effect_recent_hide_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_side_effect_recent_hide_side_effect
        FOREIGN KEY (side_effect_id) REFERENCES side_effect(side_effect_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='최근 증상 숨김';

-- 4. 시스템 증상 19개 (정본: hamalog-app design/03-symptom/screens.md, HEARTBURN = UX 결정 D23)
INSERT INTO side_effect (code, category, type, name, sort_order, member_id, created_at, version) VALUES
    ('DEPRESSED',       'EMOTION',       'SYSTEM', '우울감',            1, NULL, NOW(6), 0),
    ('ANXIOUS',         'EMOTION',       'SYSTEM', '불안/초조함',       2, NULL, NOW(6), 0),
    ('IRRITABLE',       'EMOTION',       'SYSTEM', '짜증',              3, NULL, NOW(6), 0),
    ('APATHY',          'EMOTION',       'SYSTEM', '무감정',            4, NULL, NOW(6), 0),
    ('LETHARGY',        'EMOTION',       'SYSTEM', '무기력',            5, NULL, NOW(6), 0),
    ('MOOD_SWING',      'EMOTION',       'SYSTEM', '감정기복 심함',     6, NULL, NOW(6), 0),
    ('NAUSEA',          'PHYSICAL',      'SYSTEM', '메스꺼움',          7, NULL, NOW(6), 0),
    ('HEARTBURN',       'PHYSICAL',      'SYSTEM', '속쓰림',            8, NULL, NOW(6), 0),
    ('HEADACHE',        'PHYSICAL',      'SYSTEM', '두통',              9, NULL, NOW(6), 0),
    ('DIZZINESS',       'PHYSICAL',      'SYSTEM', '어지러움',         10, NULL, NOW(6), 0),
    ('BOWEL',           'PHYSICAL',      'SYSTEM', '설사/변비',        11, NULL, NOW(6), 0),
    ('TREMOR',          'PHYSICAL',      'SYSTEM', '손발 떨림',        12, NULL, NOW(6), 0),
    ('DRY_MOUTH',       'PHYSICAL',      'SYSTEM', '입 마름',          13, NULL, NOW(6), 0),
    ('WEIGHT_CHANGE',   'PHYSIOLOGICAL', 'SYSTEM', '급격한 체중변화',  14, NULL, NOW(6), 0),
    ('APPETITE_CHANGE', 'PHYSIOLOGICAL', 'SYSTEM', '급격한 식욕 변화', 15, NULL, NOW(6), 0),
    ('LOW_LIBIDO',      'PHYSIOLOGICAL', 'SYSTEM', '성욕 저하',        16, NULL, NOW(6), 0),
    ('INATTENTION',     'COGNITIVE',     'SYSTEM', '주의력 저하(멍함)', 17, NULL, NOW(6), 0),
    ('MEMORY_LOSS',     'COGNITIVE',     'SYSTEM', '기억력 감소',      18, NULL, NOW(6), 0),
    ('CONCENTRATION',   'COGNITIVE',     'SYSTEM', '집중 어려움',      19, NULL, NOW(6), 0)
ON DUPLICATE KEY UPDATE code = code;

DROP PROCEDURE IF EXISTS v8_add_column_if_missing;
DROP PROCEDURE IF EXISTS v8_add_index_if_missing;
DROP PROCEDURE IF EXISTS v8_add_fk_if_missing;
