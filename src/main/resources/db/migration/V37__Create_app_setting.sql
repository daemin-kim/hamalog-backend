-- V37: 서버가 스스로 기록하고 기동 때 확인하는 값 (키-값 한 줄씩, AppSetting)
--
-- encryption.key-fingerprint: 이 DB 의 암호화 데이터(휴대폰·생년월일·마음일기 등)를 만든 HAMALOG_ENCRYPTION_KEY 의 지문
--   = 키 문자열의 SHA-256 소문자 hex 앞 16자 (키 자체가 아님, 백업 덤프 첫 줄의 key-sha256= 과 같은 계산).
--   앱이 기동할 때 비교해 다른 키로는 뜨지 않는다 (EncryptionKeyVerifier, docs/deploy/DEPLOY.md 10장).
--   행이 없으면 다음 기동이 그때의 키 지문을 기록한다. mysqldump 에 같이 들어가므로 복원하면 백업 때의 지문으로 돌아간다.

CREATE TABLE IF NOT EXISTS app_setting (
    setting_key VARCHAR(64) NOT NULL PRIMARY KEY COMMENT '설정 이름 (예: encryption.key-fingerprint)',
    setting_value VARCHAR(255) NOT NULL COMMENT '설정 값',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 기록한 시각'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='서버 설정 값 (기동 시 확인)';
