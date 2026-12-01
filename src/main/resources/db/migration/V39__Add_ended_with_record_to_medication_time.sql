-- V39: 복용 시각을 끝낼 때(삭제·수정) 그날 회차에 기록이 있었는지 (UX D50 [되돌리기] 판단, MedicationTime.endedWithRecord)
--
-- 지우거나 바꾼 시각의 그날 회차는 기록이 있을 때만 남는다 (deleted_at = 그날 04:00). 그 기록을 취소한 뒤 같은 날 [되돌리기](같은 PUT)로
-- 다시 기록할 수 있게 그날 안에는 새 기록을 받는데, 예전에는 '오늘 끝난 시각' 이면 기록 여부와 상관없이 받아 같은 날 회차가 둘이 됐다
-- (리뷰 M1: 기록 없던 08:00 을 지우고 08:00 을 다시 넣은 뒤 옛 08:00 기록 → 08:00 둘). 이제 끝낼 때 기록이 있던 시각만 받는다
-- (MedicationSchedule.acceptsRecord).
--
-- 이미 끝난 시각: 지금도 그 끝낸 날 회차에 기록이 남아 있으면 TRUE 로 채운다 (deleted_at 의 04:00 기준 논리적 날짜 = 끝낸 날).
-- 이미 취소한 기록은 알 수 없어 FALSE - 지운 날이 지나면 어차피 [되돌리기]를 받지 않으므로 배포한 날 그 경우만 막힌다.
-- 처음부터 없던 시각(D49, deleted_at = 2000-01-01 04:00)은 기록이 없어 FALSE 그대로.

ALTER TABLE medication_time
    ADD COLUMN ended_with_record BOOLEAN NOT NULL DEFAULT FALSE
        COMMENT '삭제·수정으로 끝낼 때 그날 회차에 기록이 있었는지 - 그날 [되돌리기] 허용 (UX D50)' AFTER deleted_at;

UPDATE medication_time t
SET t.ended_with_record = TRUE
WHERE t.deleted_at IS NOT NULL
  AND EXISTS (SELECT 1
              FROM medication_record r
              WHERE r.medication_time_id = t.medication_time_id
                AND r.scheduled_date = DATE(t.deleted_at - INTERVAL 4 HOUR));
