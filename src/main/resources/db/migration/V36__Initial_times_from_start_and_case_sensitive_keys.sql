-- V36: (1) 스케줄을 만든 날 추가한 복용 시각의 적용일을 NULL('복용 시작일부터')로, (2) 멱등 키 대소문자 구분
--
-- (1)
-- 예전에는 스케줄을 만든 날(04:00 기준 논리적 날짜) 추가한 시각의 effective_from 에 그때의 복용 시작일(start_of_ad)을 넣었다.
-- 그 뒤 시작일을 앞당기면 앞당긴 날짜들이 그 시각의 적용일 전이 되어 회차가 없고(소급 기록 400), 전체 회차·순번(D22)도 틀렸다.
-- 이제 그날 추가한 시각은 NULL 로 저장한다 (MedicationTimeService). 이미 저장된 행은 아래처럼 보수적으로 고른다:
--   1. 시각과 스케줄의 생긴 시각(created_at)이 둘 다 있고 같은 논리적 날짜 (V25 전에 만든 시각 = created_at NULL 은 건드리지 않음)
--   2. effective_from = 지금의 start_of_ad (시작일을 이미 바꾼 스케줄은 그때의 시작일을 알 수 없어 그대로 둔다)
--   3. 같은 스케줄에 그 논리적 날짜(또는 다음 날) 04:00 에 끝난 다른 시각이 없다 - 그날의 시각 수정(옛 시각 끝내고 새 시각,
--      적용일 = 그날·다음 날)이나 삭제가 섞인 스케줄은 새 시각과 옛 시각의 경계를 지키려고 그대로 둔다
-- 시작일을 바꾸지 않은 스케줄에서는 NULL 과 start_of_ad 가 같은 회차를 만들므로 화면·통계는 바뀌지 않는다.
CREATE TEMPORARY TABLE tmp_v36_initial_times AS
SELECT mt.medication_time_id
FROM medication_time mt
JOIN medication_schedule ms ON ms.medication_schedule_id = mt.medication_schedule_id
WHERE mt.effective_from IS NOT NULL
  AND mt.created_at IS NOT NULL
  AND ms.created_at IS NOT NULL
  AND DATE(mt.created_at - INTERVAL 4 HOUR) = DATE(ms.created_at - INTERVAL 4 HOUR)
  AND mt.effective_from = ms.start_of_ad
  AND NOT EXISTS (
      SELECT 1 FROM medication_time other
      WHERE other.medication_schedule_id = mt.medication_schedule_id
        AND other.medication_time_id <> mt.medication_time_id
        AND other.deleted_at IN (
            TIMESTAMP(DATE(mt.created_at - INTERVAL 4 HOUR), '04:00:00'),
            TIMESTAMP(DATE(mt.created_at - INTERVAL 4 HOUR) + INTERVAL 1 DAY, '04:00:00')));

UPDATE medication_time mt
JOIN tmp_v36_initial_times t ON t.medication_time_id = mt.medication_time_id
SET mt.effective_from = NULL;

DROP TEMPORARY TABLE tmp_v36_initial_times;

-- V36 (2) 하마씨 구매·코인 내역의 멱등 키를 대소문자를 구분해 비교 (utf8mb4_bin)
--
-- 테이블 기본 비교 규칙(utf8mb4_unicode_ci)이라 "Key-A" 와 "key-a" 를 같은 키로 봐, 다른 구매 요청이 첫 구매의 결과를
-- 받거나 유니크 제약(uk_purchase_member_idempotency·uk_coin_ledger_member_idempotency)에 걸렸다. 멱등 키는 앱이 만든
-- 그대로의 문자열이다 (Idempotency-Key 관례 - 대소문자를 바꾸지 않고 구분). 서버가 만드는 코인 내역 키
-- (MISSION:{코드}:{기간}, PURCHASE:{Idempotency-Key})도 같은 규칙. 길이는 그대로 (V14).
-- 유니크 인덱스는 컬럼을 바꾸면 새 비교 규칙으로 다시 만들어진다. 대소문자만 다른 키는 이전에 저장될 수 없었으므로 충돌이 없다.
ALTER TABLE purchase
    MODIFY COLUMN idempotency_key VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL;
ALTER TABLE coin_ledger
    MODIFY COLUMN idempotency_key VARCHAR(150) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL
        COMMENT 'MISSION:{코드}:{기간} / PURCHASE:{Idempotency-Key}';
