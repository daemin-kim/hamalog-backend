-- V18: 서버 푸시(FCM) 제거
-- 알림은 앱이 기기 로컬 알림(expo-notifications)으로 보낸다 (ux/decisions.md D3). 서버는 알림 설정만 저장한다.
-- FCM 디바이스 토큰(V3)은 더 이상 등록·발송에 쓰지 않으므로 테이블째 삭제한다 (인덱스·FK 는 테이블과 함께 삭제됨).
-- Redis Stream 메시지 큐는 DB 테이블이 없어 정리할 스키마가 없다.

DROP TABLE IF EXISTS fcm_device_token;
