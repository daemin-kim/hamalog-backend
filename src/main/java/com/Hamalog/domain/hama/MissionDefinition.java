package com.Hamalog.domain.hama;

import com.Hamalog.common.time.AppClock;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 미션 정의
 *
 * 보상·제목·노출(active)은 여기서 바꾼다 (앱 배포 없이). 시작 시 시더는 없는 미션만 넣고 기존 값은 건드리지 않는다.
 */
@Entity
@Table(name = "mission_definition")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MissionDefinition {

    /** 매일 반복 */
    public static final String CADENCE_DAILY = "DAILY";

    @Id
    @Column(name = "mission_code", length = 40)
    private String missionCode;

    @Column(name = "title", length = 50, nullable = false)
    private String title;

    @Column(name = "reward", nullable = false)
    private int reward;

    @Column(name = "cadence", length = 20, nullable = false)
    private String cadence;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active;

    /** 미완료 미션을 눌렀을 때 앱이 이동할 화면 키 (null = 이동 없음) */
    @Column(name = "target", length = 40)
    private String target;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version;

    private MissionDefinition(MissionCode code) {
        this.missionCode = code.name();
        this.title = code.getDefaultTitle();
        this.reward = code.getDefaultReward();
        this.cadence = CADENCE_DAILY;
        this.sortOrder = code.getDefaultSortOrder();
        this.active = true;
        this.target = code.getDefaultTarget();
    }

    public static MissionDefinition defaultOf(MissionCode code) {
        return new MissionDefinition(code);
    }

    /**
     * 서버가 판정할 수 있는 미션 코드 (정의 테이블에만 있고 코드에 없는 미션은 null)
     */
    public MissionCode code() {
        try {
            return MissionCode.valueOf(missionCode);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 보상 변경 (운영 조정·테스트용)
     */
    public void changeReward(int reward) {
        if (reward < 0) {
            throw new IllegalArgumentException("보상은 0 이상이어야 합니다.");
        }
        this.reward = reward;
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
