-- V12: 회원 약관 동의 저장
-- 필수 3개(만 14세 이상·서비스 이용약관·개인정보 수집·이용)는 함께만 동의할 수 있어 버전 + 시각 하나로 남긴다.
-- 선택 3개(야간 알림·홍보/마케팅·마케팅 제3자 제공)는 항목별 동의 시각, NULL = 미동의.
-- 행이 없는 회원 = 약관에 동의한 적 없음 (이전 카카오 가입자 등) → 앱이 첫 진입 때 약관 화면을 띄운다.

CREATE TABLE IF NOT EXISTS member_consent (
    member_consent_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    terms_version VARCHAR(20) NOT NULL COMMENT '동의한 필수 약관 버전',
    terms_agreed_at DATETIME(6) NOT NULL COMMENT '필수 약관 동의 시각',
    night_notification_agreed_at DATETIME(6) NULL COMMENT '(선택) 야간 알림 수신 동의 시각',
    marketing_agreed_at DATETIME(6) NULL COMMENT '(선택) 홍보·마케팅 이용 동의 시각',
    marketing_third_party_agreed_at DATETIME(6) NULL COMMENT '(선택) 마케팅 개인정보 제3자 제공 동의 시각',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT DEFAULT 0,

    CONSTRAINT uk_member_consent_member UNIQUE (member_id),
    CONSTRAINT fk_member_consent_member
        FOREIGN KEY (member_id) REFERENCES member(member_id)
        ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
COMMENT='회원 약관 동의';
