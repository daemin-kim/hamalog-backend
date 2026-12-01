-- V38: 낙관적 잠금 버전 컬럼을 NOT NULL 로 (Hibernate 7 은 @Version 컬럼을 NOT NULL 로 만든다 - 스키마 비교 경고 15건)
--
-- 예전 마이그레이션은 version BIGINT [NULL] DEFAULT 0 이었다. 앱은 늘 값을 넣으므로 NULL 인 행은 없어야 하지만,
-- 혹시 있으면 0 으로 채운 뒤 NOT NULL 로 바꾼다 (값이 NULL 이면 Hibernate 가 그 행을 아직 저장 전으로 볼 수 있다).
-- 동작 변화 없음. MySQL 8.4 InnoDB 에서 NULL → NOT NULL 은 테이블을 다시 만들지만 읽기·쓰기를 막지 않는다 (INPLACE).

UPDATE avatar_item SET version = 0 WHERE version IS NULL;
ALTER TABLE avatar_item MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE medication_record SET version = 0 WHERE version IS NULL;
ALTER TABLE medication_record MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE medication_schedule SET version = 0 WHERE version IS NULL;
ALTER TABLE medication_schedule MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE medication_schedule_group SET version = 0 WHERE version IS NULL;
ALTER TABLE medication_schedule_group MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE medication_time SET version = 0 WHERE version IS NULL;
ALTER TABLE medication_time MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE member SET version = 0 WHERE version IS NULL;
ALTER TABLE member MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE member_avatar SET version = 0 WHERE version IS NULL;
ALTER TABLE member_avatar MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE member_consent SET version = 0 WHERE version IS NULL;
ALTER TABLE member_consent MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE member_wallet SET version = 0 WHERE version IS NULL;
ALTER TABLE member_wallet MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE mission_definition SET version = 0 WHERE version IS NULL;
ALTER TABLE mission_definition MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE mood_diary SET version = 0 WHERE version IS NULL;
ALTER TABLE mood_diary MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE notification_settings SET version = 0 WHERE version IS NULL;
ALTER TABLE notification_settings MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE side_effect SET version = 0 WHERE version IS NULL;
ALTER TABLE side_effect MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE side_effect_record SET version = 0 WHERE version IS NULL;
ALTER TABLE side_effect_record MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;

UPDATE sleep_record SET version = 0 WHERE version IS NULL;
ALTER TABLE sleep_record MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;
