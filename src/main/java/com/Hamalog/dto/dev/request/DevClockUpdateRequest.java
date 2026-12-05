package com.Hamalog.dto.dev.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;

/**
 * 로컬 개발 시계 옮기기 요청 ({@code PUT /dev/clock}, 로컬 프로필 전용)
 *
 * <p>{@code offsetSeconds}(실제 시각에서 몇 초 옮길지) 와 {@code at}(서비스 시간대 벽시계 시각으로 옮기기) 중 하나만 보낸다.
 * 옮긴 뒤에도 시계는 흐르고, {@code fixed=true} 면 그 시각에서 멈춘다.
 */
@Schema(description = "로컬 개발 시계 옮기기 요청 (offsetSeconds 또는 at 중 하나)")
public record DevClockUpdateRequest(
        @Min(value = -MAX_OFFSET_SECONDS, message = "offsetSeconds 는 ±10년(±315360000초) 안이어야 합니다")
        @Max(value = MAX_OFFSET_SECONDS, message = "offsetSeconds 는 ±10년(±315360000초) 안이어야 합니다")
        @Schema(description = "실제 시각에서 옮길 초 (음수면 과거). 예: 86400 = 하루 뒤", example = "86400", nullable = true)
        Long offsetSeconds,

        @Schema(description = "옮길 벽시계 시각 (서비스 시간대, 초 단위)", example = "2026-12-01T03:59:30", nullable = true)
        LocalDateTime at,

        @Schema(description = "true 면 옮긴 시각에서 멈춘다 (기본 false: 계속 흐름)", example = "false", nullable = true)
        Boolean fixed
) {

    /** offsetSeconds 한도: 10년 */
    public static final long MAX_OFFSET_SECONDS = 10L * 365 * 24 * 60 * 60;

    /** at 으로 옮길 수 있는 연도 */
    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2100;

    /** offsetSeconds 와 at 중 정확히 하나 */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "offsetSeconds 와 at 중 하나만 보내세요")
    public boolean isSingleTarget() {
        return (offsetSeconds == null) != (at == null);
    }

    /** at 은 2000~2100년 */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "at 은 2000~2100년 사이여야 합니다")
    public boolean isAtWithinRange() {
        return at == null || (at.getYear() >= MIN_YEAR && at.getYear() <= MAX_YEAR);
    }

    /** 멈출지 (생략하면 false) */
    public boolean freeze() {
        return Boolean.TRUE.equals(fixed);
    }
}
