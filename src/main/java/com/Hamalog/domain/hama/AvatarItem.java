package com.Hamalog.domain.hama;

import com.Hamalog.common.time.AppClock;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 하마씨 꾸미기 아이템 (카탈로그)
 *
 * {@code code} 가 영구 키다. 앱은 code 로 그림을 찾고, 회원 보유 기록은 아이템 ID 로 남는다.
 * 시작 시 시더({@code HamaCatalogInitializer})가 items.json 기준으로 code 단위 upsert 한다.
 */
@Entity
@Table(name = "avatar_item",
        uniqueConstraints = @UniqueConstraint(name = "uk_avatar_item_code", columnNames = "code"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AvatarItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "avatar_item_id")
    private Long avatarItemId;

    @Column(name = "code", length = 50, nullable = false)
    private String code;

    @Column(name = "name", length = 50, nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot", length = 20, nullable = false)
    private AvatarSlot slot;

    @Column(name = "price", nullable = false)
    private int price;

    /** 그림 파일 경로 (items.json 의 file) */
    @Column(name = "asset_key", length = 200, nullable = false)
    private String assetKey;

    /** 기본 아이템: 모든 회원이 처음부터 보유 (member_item 행 없이 보유로 본다) */
    @Column(name = "is_default", nullable = false)
    private boolean defaultItem;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    private AvatarItem(AvatarItemDefinition definition) {
        this.code = definition.code();
        this.active = true;
        apply(definition);
    }

    public static AvatarItem from(AvatarItemDefinition definition) {
        return new AvatarItem(definition);
    }

    /**
     * 카탈로그 원본과 맞추기
     *
     * @return 바뀐 값이 있으면 true
     */
    public boolean syncWith(AvatarItemDefinition definition) {
        boolean changed = !Objects.equals(name, definition.name())
                || slot != definition.slot()
                || price != definition.price()
                || !Objects.equals(assetKey, definition.assetKey())
                || defaultItem != definition.defaultItem()
                || sortOrder != definition.sortOrder();
        if (changed) {
            apply(definition);
        }
        return changed;
    }

    private void apply(AvatarItemDefinition definition) {
        this.name = definition.name();
        this.slot = definition.slot();
        this.price = definition.price();
        this.assetKey = definition.assetKey();
        this.defaultItem = definition.defaultItem();
        this.sortOrder = definition.sortOrder();
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = AppClock.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = AppClock.now();
    }
}
