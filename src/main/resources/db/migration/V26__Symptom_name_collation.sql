-- V26: 증상 이름 비교 규칙을 utf8mb4_0900_ai_ci 로 (그룹 이름 V22 와 같은 이유)
--
-- side_effect 는 회원별 이름 유니크(uk_side_effect_member_name, V8)인데, 테이블 기본 비교 규칙 utf8mb4_unicode_ci(UCA 4.0)는
-- 이모지 등 보조 평면 문자를 모두 같은 글자로 본다 → 직접 입력한 "😀" 증상이 있으면 "🌿" 을 만들 때 유니크 위반이 났다.
-- utf8mb4_0900_ai_ci 는 대소문자·악센트는 무시하고 이모지는 구분한다. 길이는 V1 VARCHAR(255) 그대로 (증상 20자 최악 160, V22 주석).
-- 유니크 인덱스는 컬럼을 바꾸면 새 비교 규칙으로 다시 만들어진다. 운영은 빈 DB 에서 시작한다 (DEPLOY.md).
ALTER TABLE side_effect
    MODIFY COLUMN name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;
