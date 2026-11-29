-- V23: 복약 그룹 무결성 - 회원 FK·NOT NULL·회원별 이름 유니크·목록 인덱스
--
-- V2 가 member_id 를 NULL 허용으로, FK·인덱스 없이 추가했다. 그룹 이름 중복은 앱에서만 확인해 동시 생성이면 같은 이름이 둘 생겼다.

-- 1) 회원이 없는 그룹(고아) 정리. 약 연결 행은 V1 FK(ON DELETE CASCADE)로 같이 지워진다
DELETE g FROM medication_schedule_group g
LEFT JOIN member m ON m.member_id = g.member_id
WHERE m.member_id IS NULL;

-- 2) 같은 회원의 같은 이름(V22 비교 규칙 utf8mb4_0900_ai_ci) 그룹: 가장 먼저 만든 것(작은 ID)은 그대로,
--    나머지는 이름 뒤에 " (그룹 ID)" 를 붙인다 (약 연결은 그대로)
UPDATE medication_schedule_group g
JOIN (
    SELECT member_id, name, MIN(medication_schedule_group_id) AS keep_id
    FROM medication_schedule_group
    GROUP BY member_id, name
    HAVING COUNT(*) > 1
) dup ON dup.member_id = g.member_id AND dup.name = g.name AND g.medication_schedule_group_id <> dup.keep_id
SET g.name = CONCAT(LEFT(g.name, 130), ' (', g.medication_schedule_group_id, ')');

-- 3) 회원 필수 + FK (회원을 지우면 그룹도 지운다)
ALTER TABLE medication_schedule_group
    MODIFY COLUMN member_id BIGINT NOT NULL COMMENT '회원 ID';

ALTER TABLE medication_schedule_group
    ADD CONSTRAINT fk_medication_schedule_group_member
        FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE CASCADE;

-- 4) 회원별 이름 유니크 (동시 생성·이름 변경 경합은 409 DUPLICATE_GROUP_NAME) - FK 인덱스도 겸한다
ALTER TABLE medication_schedule_group
    ADD CONSTRAINT uk_medication_schedule_group_member_name UNIQUE (member_id, name);

-- 5) 그룹 목록(회원별 최근 만든 순) 인덱스, 생성 시각은 다른 시각 컬럼처럼 DATETIME(6)
--    (V2 의 TIMESTAMP 는 세션 시간대로 바뀌어 읽히고 2038 년 한계가 있다)
ALTER TABLE medication_schedule_group
    MODIFY COLUMN created_at DATETIME(6) NULL;

CREATE INDEX idx_medication_schedule_group_member_created
    ON medication_schedule_group (member_id, created_at);
