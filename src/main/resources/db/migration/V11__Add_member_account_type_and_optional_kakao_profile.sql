-- V11: 회원 계정 종류(account_type) 추가, 카카오 가입자의 이름·휴대폰·생년월일을 선택값으로
-- 카카오 가입자는 이름·휴대폰·생년월일을 받지 않는다 (hamalog-app ux/decisions.md D1).
-- 이메일 가입은 SignupRequest 에서 세 값을 계속 필수로 검증한다.

ALTER TABLE member
    ADD COLUMN account_type VARCHAR(10) NOT NULL DEFAULT 'EMAIL' AFTER password,
    MODIFY COLUMN name VARCHAR(15) NULL,
    MODIFY COLUMN phone_number VARCHAR(255) NULL,
    MODIFY COLUMN birthday VARCHAR(255) NULL;

-- 기존 카카오 회원 백필: 비밀번호 대신 '{oauth2}' 표식이 들어 있는 계정
UPDATE member SET account_type = 'KAKAO' WHERE password = '{oauth2}';

-- 참고: 기존 카카오 회원의 가짜 전화번호·생년월일은 암호화돼 있어 SQL 로 지울 수 없다.
--       다음 카카오 로그인 때 Member.normalizeKakaoAccount() 가 지운다.
