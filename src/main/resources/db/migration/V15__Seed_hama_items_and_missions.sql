-- V15: 하마씨 아이템 24개 · 미션 3개 시드
-- MySQL 8.0
--
-- 원본: hamalog-app design/assets/hama-items/items.json (백엔드 복사본 src/main/resources/hama/items.json)
-- 가격 G-5: 얼굴 10 · 액세서리 15 · 옷 20 · 배경 30, 슬롯마다 기본 1개(0코인) + 유료 5개.
-- 미션 G-2·G-3: 출석 5 · 오늘 약 기록 10 · 기분 기록 5 (하루 상한 20).
-- code / mission_code 유니크 키 기준으로 이미 있으면 건너뛴다. 애플리케이션 시작 시 시더
-- (HamaCatalogInitializer) 가 같은 items.json 으로 아이템 이름·가격·순서를 다시 맞춘다 (미션은 없는 것만 추가).

INSERT INTO mission_definition (mission_code, title, reward, cadence, sort_order, active, target, created_at, version) VALUES
    ('ATTENDANCE',        '출석',         5, 'DAILY', 1, TRUE, NULL,         NOW(6), 0),
    ('DOSE_ALL_RECORDED', '오늘 약 기록', 10, 'DAILY', 2, TRUE, 'HOME_DOSES', NOW(6), 0),
    ('MOOD_RECORDED',     '기분 기록',    5, 'DAILY', 3, TRUE, 'MOOD_DIARY', NOW(6), 0)
ON DUPLICATE KEY UPDATE mission_code = mission_code;

INSERT INTO avatar_item (code, name, slot, price, asset_key, is_default, active, sort_order, created_at, version) VALUES
    ('face_basic', '기본 얼굴', 'FACE', 0, 'face/face-basic.svg', TRUE, TRUE, 0, NOW(6), 0),
    ('face_smile', '웃는 얼굴', 'FACE', 10, 'face/face-smile.svg', FALSE, TRUE, 1, NOW(6), 0),
    ('face_blush', '발그레', 'FACE', 10, 'face/face-blush.svg', FALSE, TRUE, 2, NOW(6), 0),
    ('face_wink', '윙크', 'FACE', 10, 'face/face-wink.svg', FALSE, TRUE, 3, NOW(6), 0),
    ('face_sleepy', '졸린 얼굴', 'FACE', 10, 'face/face-sleepy.svg', FALSE, TRUE, 4, NOW(6), 0),
    ('face_sparkle', '반짝 눈', 'FACE', 10, 'face/face-sparkle.svg', FALSE, TRUE, 5, NOW(6), 0),
    ('acc_sprout', '새싹', 'ACCESSORY', 0, 'accessory/acc-sprout.svg', TRUE, TRUE, 0, NOW(6), 0),
    ('acc_ribbon', '리본', 'ACCESSORY', 15, 'accessory/acc-ribbon.svg', FALSE, TRUE, 1, NOW(6), 0),
    ('acc_glasses', '동그란 안경', 'ACCESSORY', 15, 'accessory/acc-glasses.svg', FALSE, TRUE, 2, NOW(6), 0),
    ('acc_cap', '야구 모자', 'ACCESSORY', 15, 'accessory/acc-cap.svg', FALSE, TRUE, 3, NOW(6), 0),
    ('acc_flower', '꽃 화관', 'ACCESSORY', 15, 'accessory/acc-flower.svg', FALSE, TRUE, 4, NOW(6), 0),
    ('acc_crown', '왕관', 'ACCESSORY', 15, 'accessory/acc-crown.svg', FALSE, TRUE, 5, NOW(6), 0),
    ('clothes_tshirt', '기본 티셔츠', 'CLOTHES', 0, 'clothes/clothes-tshirt.svg', TRUE, TRUE, 0, NOW(6), 0),
    ('clothes_pajama', '잠옷 세트', 'CLOTHES', 20, 'clothes/clothes-pajama.svg', FALSE, TRUE, 1, NOW(6), 0),
    ('clothes_stripe', '줄무늬 티', 'CLOTHES', 20, 'clothes/clothes-stripe.svg', FALSE, TRUE, 2, NOW(6), 0),
    ('clothes_raincoat', '노란 우비', 'CLOTHES', 20, 'clothes/clothes-raincoat.svg', FALSE, TRUE, 3, NOW(6), 0),
    ('clothes_overall', '멜빵바지', 'CLOTHES', 20, 'clothes/clothes-overall.svg', FALSE, TRUE, 4, NOW(6), 0),
    ('clothes_hoodie', '초록 후드티', 'CLOTHES', 20, 'clothes/clothes-hoodie.svg', FALSE, TRUE, 5, NOW(6), 0),
    ('bg_sky', '하늘', 'BACKGROUND', 0, 'background/bg-sky.svg', TRUE, TRUE, 0, NOW(6), 0),
    ('bg_room', '아늑한 방', 'BACKGROUND', 30, 'background/bg-room.svg', FALSE, TRUE, 1, NOW(6), 0),
    ('bg_park', '공원', 'BACKGROUND', 30, 'background/bg-park.svg', FALSE, TRUE, 2, NOW(6), 0),
    ('bg_night', '밤하늘', 'BACKGROUND', 30, 'background/bg-night.svg', FALSE, TRUE, 3, NOW(6), 0),
    ('bg_beach', '바닷가', 'BACKGROUND', 30, 'background/bg-beach.svg', FALSE, TRUE, 4, NOW(6), 0),
    ('bg_blossom', '벚꽃', 'BACKGROUND', 30, 'background/bg-blossom.svg', FALSE, TRUE, 5, NOW(6), 0)
ON DUPLICATE KEY UPDATE code = code;
