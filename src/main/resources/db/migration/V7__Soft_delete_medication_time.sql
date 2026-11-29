-- V7: 복용 시간 soft delete
-- medication_record.medication_time_id FK 가 ON DELETE CASCADE 라 복용 시간 행을 지우면
-- 그 시간의 과거 복약 기록까지 함께 사라졌다. 이제 삭제 시각만 기록하고 행은 남긴다.
-- 삭제 이후 예정 회차는 만들지 않고, 삭제 전 회차·기록·통계는 보존한다.

ALTER TABLE medication_time
    ADD COLUMN deleted_at DATETIME NULL COMMENT '삭제 시각 (soft delete)' AFTER take_time;

-- 엔티티(MedicationTime)의 @Version 컬럼. V1 에 빠져 있어 Flyway 로만 만든 DB 에서 ddl-auto=validate 가 실패했다.
ALTER TABLE medication_time
    ADD COLUMN version BIGINT NULL DEFAULT 0;
