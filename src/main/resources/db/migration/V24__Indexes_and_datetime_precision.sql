-- V24: 자주 쓰는 조회 인덱스 추가, UNIQUE 와 겹치는 인덱스 제거, 시각 컬럼 정밀도 맞추기

-- 1) 복약 기록: 스케줄별 회차 기록 (회차 진행·전체 회차 계산, 내보내기). 이 인덱스가 FK(medication_schedule_id)도 받치므로
--    앞부분이 같은 단일 컬럼 인덱스는 지운다
CREATE INDEX idx_medication_record_schedule_date ON medication_record (medication_schedule_id, scheduled_date);
DROP INDEX idx_medication_record_schedule ON medication_record;

-- 2) 로그인 기록: 회원별 최근 로그인 (로그인 기록·세션 목록). FK(member_id)는 이 인덱스와 idx_login_history_active 가 받친다
CREATE INDEX idx_login_history_member_login_time ON login_history (member_id, login_time);
DROP INDEX idx_login_history_member_id ON login_history;

-- 3) UNIQUE 제약·다른 인덱스와 겹치는 인덱스 (V1 의 컬럼 UNIQUE + 따로 만든 INDEX, 앞부분이 같은 인덱스).
--    MySQL sys.schema_redundant_indexes 로 확인 (MySqlMigrationVerificationTest)
DROP INDEX idx_refresh_tokens_token_value ON refresh_tokens;   -- token_value UNIQUE
DROP INDEX idx_member_login_id ON member;                      -- login_id UNIQUE
DROP INDEX idx_mood_diary_member_id ON mood_diary;             -- uk_mood_diary_member_date (member_id, diary_date) 의 앞부분
DROP INDEX idx_side_effect_record_member ON side_effect_record; -- idx_side_effect_record_member_created (V8) 의 앞부분

-- 4) 약관 동의 시각을 다른 동의 시각(V12, DATETIME(6))과 같은 정밀도로 (V20·V21 에서 DATETIME 으로 추가됐다)
ALTER TABLE member_consent
    MODIFY COLUMN sensitive_info_agreed_at DATETIME(6) NULL,
    MODIFY COLUMN age_over14_agreed_at DATETIME(6) NULL,
    MODIFY COLUMN terms_of_service_agreed_at DATETIME(6) NULL,
    MODIFY COLUMN privacy_policy_agreed_at DATETIME(6) NULL;
