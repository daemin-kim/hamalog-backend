-- V11: 회원 계정 종류(account_type) 추가, 소셜(카카오·Apple) 가입자의 이름·휴대폰·생년월일을 선택값으로,
--      Apple 로그인용 컬럼(연락 이메일·이메일 전달 중단 시각·탈퇴 시 폐기할 Apple refresh token)
-- 소셜 가입자는 휴대폰·생년월일을 받지 않는다 (hamalog-app ux/decisions.md D1, D29).
-- 이메일 가입은 SignupRequest 에서 이름·휴대폰·생년월일을 계속 필수로 검증한다.

-- (H2 로도 문법 확인할 수 있게 변경마다 문장을 나눈다)
ALTER TABLE member ADD COLUMN account_type VARCHAR(10) NOT NULL DEFAULT 'EMAIL' AFTER password;
ALTER TABLE member ADD COLUMN email VARCHAR(255) NULL COMMENT '소셜 계정이 준 연락 이메일 (Apple 가림 주소 포함)';
ALTER TABLE member ADD COLUMN email_disabled_at DATETIME(6) NULL COMMENT 'Apple 이메일 전달 중단 알림 시각';
ALTER TABLE member ADD COLUMN apple_refresh_token VARCHAR(1024) NULL COMMENT '탈퇴 시 폐기할 Apple refresh token (암호화)';
ALTER TABLE member MODIFY COLUMN name VARCHAR(15) NULL;
ALTER TABLE member MODIFY COLUMN phone_number VARCHAR(255) NULL;
ALTER TABLE member MODIFY COLUMN birthday VARCHAR(255) NULL;

-- 기존 카카오 회원 백필: 비밀번호 대신 '{oauth2}' 표식이 들어 있는 계정 (Apple 로그인은 이번에 처음 생김)
UPDATE member SET account_type = 'KAKAO' WHERE password = '{oauth2}';

-- 참고: 기존 카카오 회원의 가짜 전화번호·생년월일은 암호화돼 있어 SQL 로 지울 수 없다.
--       다음 카카오 로그인 때 Member.normalizeKakaoAccount() 가 지운다.
