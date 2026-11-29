package com.Hamalog.domain.hama;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 하마씨 착용 상태 (회원당 1행)
 *
 * 슬롯마다 아이템을 정확히 1개 착용한다. 행이 없으면 모든 슬롯이 기본 아이템이다.
 * 착용 아이템은 반드시 보유한 아이템이어야 한다 (서비스에서 검증).
 */
@Entity
@Table(name = "member_avatar")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberAvatar {

    @Id
    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "clothes_item_id", nullable = false)
    private Long clothesItemId;

    @Column(name = "accessory_item_id", nullable = false)
    private Long accessoryItemId;

    @Column(name = "face_item_id", nullable = false)
    private Long faceItemId;

    @Column(name = "background_item_id", nullable = false)
    private Long backgroundItemId;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    /**
     * 슬롯별 아이템으로 생성 (모든 슬롯 필수)
     */
    public MemberAvatar(Long memberId, Map<AvatarSlot, Long> itemIdBySlot, LocalDateTime now) {
        this.memberId = memberId;
        for (AvatarSlot slot : AvatarSlot.values()) {
            Long itemId = itemIdBySlot.get(slot);
            if (itemId == null) {
                throw new IllegalArgumentException("모든 슬롯에 아이템이 있어야 합니다: " + slot);
            }
            equip(slot, itemId, now);
        }
    }

    public void equip(AvatarSlot slot, Long itemId, LocalDateTime now) {
        switch (slot) {
            case CLOTHES -> this.clothesItemId = itemId;
            case ACCESSORY -> this.accessoryItemId = itemId;
            case FACE -> this.faceItemId = itemId;
            case BACKGROUND -> this.backgroundItemId = itemId;
        }
        this.updatedAt = now;
    }

    public Long itemIdOf(AvatarSlot slot) {
        return switch (slot) {
            case CLOTHES -> clothesItemId;
            case ACCESSORY -> accessoryItemId;
            case FACE -> faceItemId;
            case BACKGROUND -> backgroundItemId;
        };
    }

    public Map<AvatarSlot, Long> itemIds() {
        Map<AvatarSlot, Long> ids = new EnumMap<>(AvatarSlot.class);
        for (AvatarSlot slot : AvatarSlot.values()) {
            ids.put(slot, itemIdOf(slot));
        }
        return ids;
    }
}
