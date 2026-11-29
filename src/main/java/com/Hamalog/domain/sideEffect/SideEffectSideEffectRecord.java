package com.Hamalog.domain.sideEffect;

import com.Hamalog.domain.idClass.SideEffectSideEffectRecordId;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@IdClass(SideEffectSideEffectRecordId.class)
@EqualsAndHashCode(of = {"sideEffectRecordId", "sideEffectId"})
public class SideEffectSideEffectRecord {
    @Id
    @Column(name = "side_effect_record_id")
    private Long sideEffectRecordId;

    @Id
    @Column(name = "side_effect_id")
    private Long sideEffectId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_effect_record_id", insertable = false, updatable = false)
    private SideEffectRecord sideEffectRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "side_effect_id", insertable = false, updatable = false)
    private SideEffect sideEffect;

    @Column(nullable = false)
    private Integer degree;

    // ========== 도메인 로직 ==========

    /** 심각도 최솟값 (약함) */
    public static final int MIN_DEGREE = 1;

    /** 심각도 최댓값 (심각함). 약함=1 · 불편함=2 · 심각함=3 (UX 결정 D5) */
    public static final int MAX_DEGREE = 3;

    /**
     * 심각도가 허용 범위(1-3)인지 확인
     */
    public static boolean isValidDegree(Integer degree) {
        return degree != null && degree >= MIN_DEGREE && degree <= MAX_DEGREE;
    }

    /**
     * 증상 정도 업데이트
     * @param degree 새로운 증상 정도 (1-3)
     */
    public void updateDegree(Integer degree) {
        if (!isValidDegree(degree)) {
            throw new IllegalArgumentException("Degree must be between " + MIN_DEGREE + " and " + MAX_DEGREE);
        }
        this.degree = degree;
    }

    /**
     * 증상 정도가 심각한지 확인 (3 = 심각함)
     * @return 심각하면 true
     */
    public boolean isSevere() {
        return this.degree != null && this.degree >= MAX_DEGREE;
    }
}
