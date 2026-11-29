-- V17: 복약 그룹 — 색을 디자인 팔레트 키로, 약 1개당 그룹 0~1개 (hamalog-app ux/gaps.md G-I6·G-I8)
-- 색 키: RED ORANGE YELLOW GREEN TEAL BLUE PURPLE PINK (design/system/02-color.md §6). 실제 색·다크 모드는 앱 토큰이 맡는다.
-- (MySQL 전용 문법 포함. 운영처럼 Flyway 를 끄고 ddl-auto 로 돌 때는 MedicationGroupColorConverter 가 읽을 때 hex → 키로 바꾼다)

-- 0. V1 의 group_name 을 엔티티 컬럼 name 으로 맞춘다 (Flyway 로만 만든 DB 에서 그룹 저장이 안 되던 문제), version 추가
DROP PROCEDURE IF EXISTS align_medication_schedule_group_columns;
DELIMITER //
CREATE PROCEDURE align_medication_schedule_group_columns()
BEGIN
    IF EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'medication_schedule_group' AND COLUMN_NAME = 'group_name'
    ) AND NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'medication_schedule_group' AND COLUMN_NAME = 'name'
    ) THEN
        ALTER TABLE medication_schedule_group CHANGE COLUMN group_name name VARCHAR(20) NOT NULL;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'medication_schedule_group' AND COLUMN_NAME = 'version'
    ) THEN
        ALTER TABLE medication_schedule_group ADD COLUMN version BIGINT DEFAULT 0;
    END IF;
END //
DELIMITER ;
CALL align_medication_schedule_group_columns();
DROP PROCEDURE IF EXISTS align_medication_schedule_group_columns;

-- 1. 색: 자유 hex(#RRGGBB) → 가장 가까운 팔레트 키 (라이트 모드 fill 과의 RGB 거리)
ALTER TABLE medication_schedule_group MODIFY COLUMN color VARCHAR(20) NULL COMMENT '그룹 색 팔레트 키';

UPDATE medication_schedule_group g
SET g.color = (
    SELECT p.color_key
    FROM (
        SELECT 'RED' AS color_key, 237 AS r, 74 AS gr, 73 AS b
        UNION ALL SELECT 'ORANGE', 217, 103, 9
        UNION ALL SELECT 'YELLOW', 187, 126, 0
        UNION ALL SELECT 'GREEN', 0, 166, 113
        UNION ALL SELECT 'TEAL', 10, 161, 155
        UNION ALL SELECT 'BLUE', 0, 116, 192
        UNION ALL SELECT 'PURPLE', 162, 113, 214
        UNION ALL SELECT 'PINK', 204, 99, 152
    ) p
    ORDER BY POW(CONV(SUBSTRING(g.color, 2, 2), 16, 10) - p.r, 2)
           + POW(CONV(SUBSTRING(g.color, 4, 2), 16, 10) - p.gr, 2)
           + POW(CONV(SUBSTRING(g.color, 6, 2), 16, 10) - p.b, 2)
    LIMIT 1
)
WHERE g.color REGEXP '^#[0-9A-Fa-f]{6}$';

-- 색이 없거나 알 수 없는 값이면 BLUE
UPDATE medication_schedule_group
SET color = 'BLUE'
WHERE color IS NULL OR color NOT IN ('RED', 'ORANGE', 'YELLOW', 'GREEN', 'TEAL', 'BLUE', 'PURPLE', 'PINK');

ALTER TABLE medication_schedule_group MODIFY COLUMN color VARCHAR(20) NOT NULL DEFAULT 'BLUE' COMMENT '그룹 색 팔레트 키';

-- 2. 약 1개당 그룹 0~1개: 여러 그룹에 걸린 약은 가장 먼저 만든 그룹(작은 ID)만 남기고 유니크 제약
DELETE l1 FROM medication_schedule_medication_schedule_group l1
JOIN medication_schedule_medication_schedule_group l2
  ON l1.medication_schedule_id = l2.medication_schedule_id
 AND l1.medication_schedule_group_id > l2.medication_schedule_group_id;

CREATE UNIQUE INDEX uk_schedule_group_link_schedule
    ON medication_schedule_medication_schedule_group (medication_schedule_id);
