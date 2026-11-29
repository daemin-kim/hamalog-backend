-- V14: 하마씨 꾸미기 · 코인 · 미션 (게임화, hamalog-app ux/gaps.md H · D18 · D25 · G-1~G-6)
-- MySQL 8.0 (CHECK 제약은 8.0.16 부터 적용)
--
-- 동시성: 코인을 바꾸는 요청은 member_wallet 행을 SELECT … FOR UPDATE 로 잠근 뒤 진행한다 (회원 단위 직렬화).
-- 멱등: coin_ledger(member_id, idempotency_key), mission_completion(member_id, mission_code, period_key),
--       purchase(member_id, idempotency_key), member_item(member_id, avatar_item_id) UNIQUE.
-- 기본 아이템은 모든 회원이 보유한 것으로 보므로 member_item 행을 만들지 않는다.
-- 운영은 ddl-auto=update 로 테이블이 먼저 생겼을 수 있어 IF NOT EXISTS 로 만든다 (V9 와 같은 방식).

-- 1. 아이템 카탈로그 (code = 영구 키, 시드는 V15)
CREATE TABLE IF NOT EXISTS avatar_item (
    avatar_item_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(50) NOT NULL COMMENT '영구 키 (예: clothes_pajama)',
    name VARCHAR(50) NOT NULL,
    slot VARCHAR(20) NOT NULL COMMENT 'CLOTHES / ACCESSORY / FACE / BACKGROUND',
    price INT NOT NULL COMMENT '코인 (기본 아이템 0)',
    asset_key VARCHAR(200) NOT NULL COMMENT '그림 파일 경로 (items.json file)',
    is_default BOOLEAN NOT NULL DEFAULT FALSE COMMENT '모든 회원이 처음부터 보유·착용',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT NULL DEFAULT 0,
    CONSTRAINT uk_avatar_item_code UNIQUE (code),
    CONSTRAINT chk_avatar_item_price CHECK (price >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='하마씨 아이템';

-- 2. 미션 정의 (보상·제목·노출은 여기서 바꾼다, 시드는 V15)
CREATE TABLE IF NOT EXISTS mission_definition (
    mission_code VARCHAR(40) PRIMARY KEY COMMENT 'ATTENDANCE / DOSE_ALL_RECORDED / MOOD_RECORDED',
    title VARCHAR(50) NOT NULL,
    reward INT NOT NULL,
    cadence VARCHAR(20) NOT NULL DEFAULT 'DAILY',
    sort_order INT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    target VARCHAR(40) NULL COMMENT '미완료 미션을 눌렀을 때 앱 이동 키',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT NULL DEFAULT 0,
    CONSTRAINT chk_mission_definition_reward CHECK (reward >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='미션 정의';

-- 3. 코인 지갑 (회원당 1행, 회원 단위 잠금 대상)
CREATE TABLE IF NOT EXISTS member_wallet (
    member_id BIGINT PRIMARY KEY,
    balance INT NOT NULL DEFAULT 0,
    last_seen_ledger_id BIGINT NULL COMMENT '하마씨 화면을 마지막으로 봤을 때의 마지막 내역 ID (점 배지)',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT NULL DEFAULT 0,
    CONSTRAINT chk_member_wallet_balance CHECK (balance >= 0),
    CONSTRAINT fk_member_wallet_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='코인 지갑';

-- 4. 코인 내역 (추가만 함)
CREATE TABLE IF NOT EXISTS coin_ledger (
    coin_ledger_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    amount INT NOT NULL COMMENT '+ 적립 / - 사용',
    type VARCHAR(20) NOT NULL COMMENT 'MISSION / PURCHASE / ADJUST',
    title VARCHAR(100) NOT NULL COMMENT '표시 문구',
    ref_type VARCHAR(30) NULL COMMENT 'MISSION_COMPLETION / PURCHASE',
    ref_id BIGINT NULL,
    idempotency_key VARCHAR(150) NOT NULL COMMENT 'MISSION:{코드}:{기간} / PURCHASE:{Idempotency-Key}',
    balance_after INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_coin_ledger_member_idempotency UNIQUE (member_id, idempotency_key),
    INDEX idx_coin_ledger_member_id (member_id, coin_ledger_id),
    CONSTRAINT fk_coin_ledger_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='코인 내역';

-- 5. 미션 달성 (회원·미션·기간당 1건 = 하루 1회 지급의 근거, 기록을 지워도 남음)
CREATE TABLE IF NOT EXISTS mission_completion (
    mission_completion_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    mission_code VARCHAR(40) NOT NULL,
    period_key VARCHAR(20) NOT NULL COMMENT '논리적 날짜 (04:00 기준, 예: 2026-11-29)',
    coins INT NOT NULL COMMENT '실제 지급액 (하루 상한에 걸리면 작거나 0)',
    ledger_id BIGINT NULL COMMENT '적립 내역 (0코인이면 NULL)',
    completed_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_mission_completion_member_mission_period UNIQUE (member_id, mission_code, period_key),
    INDEX idx_mission_completion_member_period (member_id, period_key),
    CONSTRAINT fk_mission_completion_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_mission_completion_definition
        FOREIGN KEY (mission_code) REFERENCES mission_definition(mission_code),
    CONSTRAINT fk_mission_completion_ledger
        FOREIGN KEY (ledger_id) REFERENCES coin_ledger(coin_ledger_id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='미션 달성';

-- 6. 구매 (멱등 키당 1건)
CREATE TABLE IF NOT EXISTS purchase (
    purchase_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    item_ids VARCHAR(500) NOT NULL COMMENT '결제한 아이템 ID (쉼표 구분)',
    total_price INT NOT NULL,
    balance_after INT NOT NULL COMMENT '결제 직후 잔액 (같은 키 재요청 응답용)',
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_purchase_member_idempotency UNIQUE (member_id, idempotency_key),
    CONSTRAINT fk_purchase_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='아이템 구매';

-- 7. 보유 아이템 (구매한 것만, 기본 아이템은 행 없음)
CREATE TABLE IF NOT EXISTS member_item (
    member_item_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    avatar_item_id BIGINT NOT NULL,
    purchase_id BIGINT NULL,
    acquired_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_member_item_member_item UNIQUE (member_id, avatar_item_id),
    INDEX idx_member_item_avatar_item (avatar_item_id),
    CONSTRAINT fk_member_item_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_member_item_avatar_item
        FOREIGN KEY (avatar_item_id) REFERENCES avatar_item(avatar_item_id),
    CONSTRAINT fk_member_item_purchase
        FOREIGN KEY (purchase_id) REFERENCES purchase(purchase_id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='보유 아이템';

-- 8. 착용 상태 (회원당 1행, 없으면 전부 기본 아이템)
CREATE TABLE IF NOT EXISTS member_avatar (
    member_id BIGINT PRIMARY KEY,
    clothes_item_id BIGINT NOT NULL,
    accessory_item_id BIGINT NOT NULL,
    face_item_id BIGINT NOT NULL,
    background_item_id BIGINT NOT NULL,
    updated_at DATETIME(6) NULL,
    version BIGINT NULL DEFAULT 0,
    CONSTRAINT fk_member_avatar_member
        FOREIGN KEY (member_id) REFERENCES member(member_id) ON DELETE CASCADE,
    CONSTRAINT fk_member_avatar_clothes FOREIGN KEY (clothes_item_id) REFERENCES avatar_item(avatar_item_id),
    CONSTRAINT fk_member_avatar_accessory FOREIGN KEY (accessory_item_id) REFERENCES avatar_item(avatar_item_id),
    CONSTRAINT fk_member_avatar_face FOREIGN KEY (face_item_id) REFERENCES avatar_item(avatar_item_id),
    CONSTRAINT fk_member_avatar_background FOREIGN KEY (background_item_id) REFERENCES avatar_item(avatar_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='하마씨 착용';
