-- V22: 마음 일기 암호화 컬럼을 TEXT 로
--
-- 템플릿 답변(최대 500자)·자유 형식 내용(최대 1500자)은 AES-256-GCM 으로 암호화해 Base64 로 저장한다
-- (EncryptedStringConverter). 암호문 길이 = 4 × ceil((평문 UTF-8 바이트 + 28) / 3)  (IV 12 + 인증 태그 16 바이트).
-- 한글은 글자당 3바이트라 500자 → 2,040자, 1,500자 → 6,040자가 되어 VARCHAR(500)/VARCHAR(1500) 을 넘었다
-- (한글 약 115자/365자부터 저장이 "Data too long" 으로 실패). TEXT(65,535 바이트)는 최대 길이도 여유가 있다.
--
-- 다른 암호화 컬럼은 최대 입력 기준으로 충분하다 (바꾸지 않음):
--   member.phone_number   VARCHAR(255)  휴대폰 11자리(정규식 고정) → 52자
--   member.birthday       VARCHAR(255)  yyyy-MM-dd 10자 → 52자
--   member.apple_refresh_token VARCHAR(1024)  평문 739바이트까지 (Apple refresh token 은 수십~100여 자)
--   side_effect_record.description TEXT  (이미 TEXT)

ALTER TABLE mood_diary
    MODIFY COLUMN template_answer1 TEXT NULL,
    MODIFY COLUMN template_answer2 TEXT NULL,
    MODIFY COLUMN template_answer3 TEXT NULL,
    MODIFY COLUMN template_answer4 TEXT NULL,
    MODIFY COLUMN free_content TEXT NULL;
