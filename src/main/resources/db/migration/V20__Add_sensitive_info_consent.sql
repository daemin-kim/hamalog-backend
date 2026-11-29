-- 건강 정보(민감정보) 처리 동의 시각 (개인정보보호법 제23조: 일반 수집·이용 동의와 별도)
-- 필수 약관 v2 부터 포함. v1 동의 회원은 다음 접속 때 재동의하면서 채워진다.
ALTER TABLE member_consent ADD COLUMN sensitive_info_agreed_at DATETIME NULL;
