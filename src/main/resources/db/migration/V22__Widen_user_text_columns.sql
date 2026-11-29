-- V22: 사용자 입력 텍스트 컬럼을 입력 한도의 최악 길이에 맞춘다
--
-- 입력 한도는 보이는 글자(grapheme) 수다 (QA-015, validation.MaxGraphemes): 일기 자유 1,500자 · 템플릿 답 500자 ·
-- 약 이름·병원 이름 20자 · 약 메모 200자 · 그룹 이름 20자 · 그룹 설명 100자 · 증상 직접 입력 20자.
-- 이모지·결합 문자는 한 글자가 여러 UTF-16 단위라, 서버는 UTF-16 길이도 한도 × 8 까지만 받는다 (TextLength).
-- 그래서 한도 N 글자 필드의 최악 크기 = 코드 포인트 8N 개 = UTF-8 24N 바이트.
--
-- 1) 마음 일기 본문 (AES-256-GCM 암호화 + Base64, EncryptedStringConverter)
--    암호문 길이 = 4 × ceil((평문 UTF-8 바이트 + 28) / 3)  (IV 12 + 인증 태그 16 바이트)
--    - 한글만: 500자 → 2,040자, 1,500자 → 6,040자 (VARCHAR(500)/(1500) 을 넘어 한글 약 115자/365자부터 저장 실패했다)
--    - 최악: 500자 → 16,040자, 1,500자 → 48,040자 → TEXT(65,535 바이트) 안
ALTER TABLE mood_diary
    MODIFY COLUMN template_answer1 TEXT NULL,
    MODIFY COLUMN template_answer2 TEXT NULL,
    MODIFY COLUMN template_answer3 TEXT NULL,
    MODIFY COLUMN template_answer4 TEXT NULL,
    MODIFY COLUMN free_content TEXT NULL;

-- 2) 평문 텍스트 (VARCHAR 길이 = 코드 포인트 수): 20자 → 160, 100자 → 800
--    약 메모(200자)는 TEXT 그대로 (최악 4,800 바이트), 증상 이름(20자)은 V1 VARCHAR(255) 그대로 (최악 160)
ALTER TABLE medication_schedule
    MODIFY COLUMN name VARCHAR(160) NOT NULL,
    MODIFY COLUMN hospital_name VARCHAR(160) NULL;

-- 그룹 이름은 회원별 유니크(V23)라 비교 규칙도 정한다: utf8mb4_unicode_ci(UCA 4.0)는 이모지 등 보조 평면 문자를
-- 모두 같은 글자로 봐 "💊"·"🌿" 이 같은 이름이 된다 → utf8mb4_0900_ai_ci (대소문자·악센트 무시, 이모지는 구분)
ALTER TABLE medication_schedule_group
    MODIFY COLUMN name VARCHAR(160) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN description VARCHAR(800) NULL;

-- 다른 암호화 컬럼은 입력이 정해져 있어 충분하다 (바꾸지 않음):
--   member.phone_number   VARCHAR(255)  휴대폰 11자리(정규식 고정) → 52자
--   member.birthday       VARCHAR(255)  yyyy-MM-dd 10자 → 52자
--   member.apple_refresh_token VARCHAR(1024)  평문 739바이트까지 (Apple refresh token 은 수십~100여 자)
--   side_effect_record.description TEXT  (이미 TEXT, 지금 API 로는 입력 없음)
