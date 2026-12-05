package com.Hamalog.domain.sideEffect;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 증상(부작용) 마스터
 *
 * - 시스템 증상: {@code code}·{@code category} 가 있고 소유 회원({@code member})이 없습니다.
 * - 사용자 정의("my") 증상: 소유 회원이 있고 code·category 가 없습니다. 본인만 보고 기록할 수 있습니다.
 *
 * {@code type} 컬럼은 예전 스키마에서 NOT NULL 로 만들어진 컬럼이라 유지합니다(SYSTEM / CUSTOM 저장).
 * 운영은 Flyway 가 꺼진 채 ddl-auto=update 로 스키마가 관리되므로, 매핑을 빼면 INSERT 가 실패할 수 있습니다.
 */
@Entity
@Table(name = "side_effect",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_side_effect_code", columnNames = "code"),
                @UniqueConstraint(name = "uk_side_effect_member_name", columnNames = {"member_id", "name"})
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SideEffect {

    public static final String TYPE_SYSTEM = "SYSTEM";
    public static final String TYPE_CUSTOM = "CUSTOM";
    public static final int MAX_NAME_LENGTH = 20;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "side_effect_id")
    private Long sideEffectId;

    /** 시스템 증상의 고정 키 (예: HEADACHE). 사용자 정의 증상은 null */
    @Column(name = "code", length = 50)
    private String code;

    /** 시스템 증상 그룹. 사용자 정의 증상은 null (최근 & MY 섹션에만 노출) */
    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 20)
    private SideEffectCategory category;

    /** SYSTEM / CUSTOM (예전 스키마 호환용 컬럼) */
    @Column(length = 20, nullable = false)
    private String type;

    // 보이는 글자 20자 (이모지·결합 문자 최악 기준 UTF-16 160단위, V1 컬럼 VARCHAR(255))
    @Column(length = MAX_NAME_LENGTH * com.Hamalog.validation.TextLength.MAX_UTF16_UNITS_PER_GRAPHEME, nullable = false)
    private String name;

    /** 화면 노출 순서 (디자인 정본 표의 순서) */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 사용자 정의 증상의 소유 회원. 시스템 증상은 null */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Version
    private Long version;

    private SideEffect(String code, SideEffectCategory category, String type, String name,
                       int sortOrder, Member member) {
        this.code = code;
        this.category = category;
        this.type = type;
        this.name = name;
        this.sortOrder = sortOrder;
        this.member = member;
        this.createdAt = AppClock.now();
    }

    // ========== 생성 ==========

    /**
     * 시스템 증상 생성
     */
    public static SideEffect system(SystemSideEffect definition) {
        return new SideEffect(
                definition.getCode(),
                definition.getCategory(),
                TYPE_SYSTEM,
                definition.getDisplayName(),
                definition.getSortOrder(),
                null
        );
    }

    /**
     * 회원 소유 사용자 정의 증상 생성
     */
    public static SideEffect custom(Member owner, String name) {
        Objects.requireNonNull(owner, "사용자 정의 증상은 소유 회원이 필요합니다");
        return new SideEffect(null, null, TYPE_CUSTOM, name.strip(), 0, owner);
    }

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = AppClock.now();
        }
    }

    // ========== 도메인 로직 ==========

    /**
     * 사용자 정의("my") 증상인지 확인
     */
    public boolean isCustom() {
        return this.member != null;
    }

    /**
     * 특정 회원이 소유한 사용자 정의 증상인지 확인
     */
    public boolean isOwnedBy(Long memberId) {
        return isCustom() && memberId != null && memberId.equals(this.member.getMemberId());
    }

    /**
     * 회원이 보고 기록할 수 있는 증상인지 확인 (시스템 증상 또는 본인 증상)
     */
    public boolean isAccessibleBy(Long memberId) {
        return !isCustom() || isOwnedBy(memberId);
    }

    /**
     * 이름이 같은지 비교 (공백·대소문자 무시: "입 마름" = "입마름")
     */
    public boolean hasSameName(String otherName) {
        return normalizeName(this.name).equals(normalizeName(otherName));
    }

    /**
     * 시스템 증상 정의와 이름·그룹·순서가 다르면 정의대로 맞춘다
     *
     * @return 변경되었으면 true
     */
    public boolean syncWith(SystemSideEffect definition) {
        boolean changed = !definition.getDisplayName().equals(this.name)
                || definition.getCategory() != this.category
                || definition.getSortOrder() != this.sortOrder
                || !TYPE_SYSTEM.equals(this.type);
        if (changed) {
            this.name = definition.getDisplayName();
            this.category = definition.getCategory();
            this.sortOrder = definition.getSortOrder();
            this.type = TYPE_SYSTEM;
        }
        return changed;
    }

    /**
     * 이름 비교용 정규화 (모든 공백 제거 + 소문자)
     */
    public static String normalizeName(String name) {
        if (name == null) {
            return "";
        }
        return name.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
