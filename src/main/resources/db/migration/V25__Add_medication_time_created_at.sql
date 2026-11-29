-- V25: 복용 시각이 생긴 시각 (UX D44 등록 전 회차)
-- 스케줄 등록·시각 추가 전에 예정됐던 회차는 기록이 없으면 '놓침'이 아니라 BEFORE_REGISTRATION(중립)이다.
-- 스케줄 등록 시각은 medication_schedule.created_at, 나중에 추가·변경한 시각은 여기에 남긴다.
-- 이 컬럼 전에 만든 시각(NULL)은 스케줄 등록 시각과 적용일(effective_from)로만 판정한다.
ALTER TABLE medication_time
    ADD COLUMN created_at DATETIME(6) NULL COMMENT '복용 시각이 생긴 시각 (D44)';
