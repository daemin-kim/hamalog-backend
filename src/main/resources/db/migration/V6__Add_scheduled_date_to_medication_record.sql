-- V6: 복약 기록에 복용 회차 날짜(scheduled_date) 추가
-- 복용 회차 = (복용 시각, 논리적 날짜). 논리적 하루는 04:00 ~ 다음날 04:00 이다.
-- 회차당 기록은 1건만 허용한다 (medication_time_id, scheduled_date 유니크).

ALTER TABLE medication_record
    ADD COLUMN scheduled_date DATE NULL COMMENT '복용 회차의 논리적 날짜 (04:00 기준)' AFTER medication_time_id;

-- 기존 기록 백필: real_take_time 이 있는 기록만 그 논리적 날짜(04:00 이전이면 전날)로 채운다.
-- real_take_time 이 없는 기록(미복용)은 어느 날 회차인지 알 수 없어 NULL 로 남기며, 통계·회차 조회에서 제외된다.
-- 같은 회차에 기록이 여러 건이면 복용 완료 → 최신 순으로 1건만 날짜를 채우고 나머지는 NULL 로 둔다 (유니크 충돌 방지).
UPDATE medication_record mr
JOIN (
    SELECT medication_record_id,
           ROW_NUMBER() OVER (
               PARTITION BY medication_time_id, DATE(real_take_time - INTERVAL 4 HOUR)
               ORDER BY is_take_medication DESC, medication_record_id DESC
           ) AS rn
    FROM medication_record
    WHERE real_take_time IS NOT NULL
) ranked ON ranked.medication_record_id = mr.medication_record_id
SET mr.scheduled_date = DATE(mr.real_take_time - INTERVAL 4 HOUR)
WHERE ranked.rn = 1;

CREATE UNIQUE INDEX uk_medication_record_time_date
    ON medication_record (medication_time_id, scheduled_date);
