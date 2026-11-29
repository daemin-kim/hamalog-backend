-- V19: 알림 설정을 기기 로컬 알림용으로 재구성 (hamalog-app ux/gaps.md G17, ux/decisions.md D3·D40)
-- 알림은 앱이 expo-notifications 로 예약·발송하고, 서버는 여러 기기가 같은 설정을 쓰도록 값만 저장한다.
-- 남기는 항목 = 알림 설정 화면(ux/screens/my.md §3):
--   복용 시간 알림 전체 켜기·끄기 · 복약 리마인드(복용 시간에 기록 안 하면 30분 뒤 한 번 더) · 알림에 약 이름 보이기 ·
--   일기(21:00)·증상(20:00)·수면(09:00) 기록 알림 켜기 + 시각
-- 서버 푸시 전용이던 전체 푸시 스위치·복약 N분 전 알림·방해 금지 시간은 삭제한다.

-- (H2 MySQL 모드로도 문법 확인할 수 있게 변경마다 문장을 나눈다)

-- 1) 복용 시간 알림 전체 스위치 (기본 켬). 전체 푸시를 꺼 둔 회원은 복용 시간 알림·일기 알림도 끈 상태로 옮긴다
--    (리마인드 값은 그대로 — 복용 시간 알림이 꺼져 있으면 앱이 리마인드를 예약하지 않는다)
ALTER TABLE notification_settings ADD COLUMN dose_alarm_enabled BOOLEAN NOT NULL DEFAULT TRUE;
UPDATE notification_settings
SET dose_alarm_enabled = FALSE,
    diary_reminder_enabled = FALSE
WHERE push_enabled = FALSE;

-- 2) 일기 알림 시각은 항상 값이 있게 (꺼져 있어도 다시 켤 때 쓸 시각)
UPDATE notification_settings SET diary_reminder_time = '21:00:00' WHERE diary_reminder_time IS NULL;
ALTER TABLE notification_settings MODIFY COLUMN diary_reminder_time TIME NOT NULL DEFAULT '21:00:00';

-- 3) 추가: 알림에 약 이름 보이기(기본 끔), 증상·수면 기록 알림(기본 끔)
ALTER TABLE notification_settings ADD COLUMN show_medication_name BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification_settings ADD COLUMN symptom_reminder_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification_settings ADD COLUMN symptom_reminder_time TIME NOT NULL DEFAULT '20:00:00';
ALTER TABLE notification_settings ADD COLUMN sleep_reminder_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification_settings ADD COLUMN sleep_reminder_time TIME NOT NULL DEFAULT '09:00:00';

-- 4) 삭제: 서버 푸시 전용 항목
ALTER TABLE notification_settings DROP COLUMN push_enabled;
ALTER TABLE notification_settings DROP COLUMN medication_reminder_minutes_before;
ALTER TABLE notification_settings DROP COLUMN quiet_hours_enabled;
ALTER TABLE notification_settings DROP COLUMN quiet_hours_start;
ALTER TABLE notification_settings DROP COLUMN quiet_hours_end;
