-- V31: 회원 이름 컬럼을 입력 한도의 최악 길이로 (V22 와 같은 규칙)
--
-- 이름 한도는 보이는 글자(grapheme) 15자다 (MaxGraphemes, QA-015). 이모지·결합 문자는 한 글자가 여러 UTF-16 단위라
-- 서버는 UTF-16 길이도 한도 × 8 까지만 받는다 (TextLength) → 최악 120 코드 포인트.
-- 예전 VARCHAR(15) 는 이모지가 섞인 이름(Apple 이 준 이름 포함)을 15 UTF-16 단위에서 잘라 저장에 실패하거나 깨뜨렸다.
-- 닉네임은 ValidNickname 이 한글(완성형)·영문·숫자만 받아 10자 = 10 단위라 VARCHAR(10) 그대로 둔다.

ALTER TABLE member MODIFY COLUMN name VARCHAR(120) NULL;
