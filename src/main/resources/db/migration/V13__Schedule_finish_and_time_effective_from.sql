-- 복용 끝내기: 끝낸 시각 전의 회차·통계 보존
ALTER TABLE medication_schedule
    ADD COLUMN finished_at DATETIME NULL,
    ADD COLUMN created_at DATETIME NULL;

-- 복용 시각 적용 시작일: 복용 중에 추가한 시각이 지난 날짜에 놓친 회차를 만들지 않게
ALTER TABLE medication_time
    ADD COLUMN effective_from DATE NULL;
