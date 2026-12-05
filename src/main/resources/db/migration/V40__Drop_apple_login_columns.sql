-- V40: Apple 로그인 전용 회원 컬럼 삭제 (2026-12 소유자 결정: 카카오·Apple 로그인 제거, Google 로그인 추가)
--
-- apple_refresh_token: 탈퇴 때 Apple 에 폐기를 요청하려고 보관하던 Apple refresh token (암호화). Apple 로그인·탈퇴 시 폐기를
--                      없앴으므로 쓰는 곳이 없다. 자격 증명을 쓰지도 않으면서 남겨 두지 않는다 (운영은 첫 배포 전이라 값이 없다).
-- email_disabled_at:   Apple 서버 간 알림(email-disabled)으로 기록하던 시각. 알림 엔드포인트를 없앴다.
--
-- 그대로 두는 것: account_type 의 'KAKAO'·'APPLE' 값(옛 회원 행 - 앱은 계정 종류로 보여 주고, 새로 로그인할 수는 없다),
-- email(소셜 계정이 준 연락 이메일 - 이제 Google 계정 이메일). 새 계정 종류 'GOOGLE' 은 VARCHAR(10) 에 들어가 스키마 변경이 없다.
-- (H2 로도 문법 확인할 수 있게 변경마다 문장을 나눈다)

ALTER TABLE member DROP COLUMN apple_refresh_token;
ALTER TABLE member DROP COLUMN email_disabled_at;
