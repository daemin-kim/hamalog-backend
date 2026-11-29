-- 필수 약관 항목별 동의 시각. 재동의 때 새로 추가된 항목만 갱신해 '사용자가 실제로 체크한 시점'을 남긴다.
ALTER TABLE member_consent ADD COLUMN age_over14_agreed_at DATETIME NULL;
ALTER TABLE member_consent ADD COLUMN terms_of_service_agreed_at DATETIME NULL;
ALTER TABLE member_consent ADD COLUMN privacy_policy_agreed_at DATETIME NULL;

-- 기존 동의(v1)는 세 항목을 함께 동의한 것이므로 terms_agreed_at 으로 채운다
UPDATE member_consent
   SET age_over14_agreed_at = terms_agreed_at,
       terms_of_service_agreed_at = terms_agreed_at,
       privacy_policy_agreed_at = terms_agreed_at
 WHERE age_over14_agreed_at IS NULL;
