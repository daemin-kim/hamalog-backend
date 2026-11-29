package com.Hamalog.dto.medication.request;

import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.validation.MaxGraphemes;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record MedicationScheduleGroupUpdateRequest(
    @Size(min = 1, message = "{medicationGroup.name.size}")
    @MaxGraphemes(value = 20, message = "{medicationGroup.name.size}")
    @Schema(description = "그룹 이름 (바꿀 때만)", example = "병원 처방약")
    String name,

    @MaxGraphemes(value = 100, message = "{medicationGroup.description.size}")
    @Schema(description = "설명 (바꿀 때만, 0~100자)")
    String description,

    @Schema(description = "그룹 색 키 (바꿀 때만)", example = "BLUE")
    MedicationGroupColor color,

    @Size(max = 100, message = "한 번에 넣을 수 있는 약은 100개까지입니다")
    @Schema(description = "그룹에 들어 있을 약 ID 전체 (보내면 이 목록으로 바꾼다: 빠진 약은 그룹에서 빠지고, "
            + "다른 그룹에 있던 약은 옮겨진다. 생략(null)하면 약 구성은 그대로, [] 면 모두 뺀다)", example = "[101, 103]")
    List<@NotNull Long> scheduleIds
) {
    /** 하위 호환·테스트용 (약 구성은 그대로) */
    public MedicationScheduleGroupUpdateRequest(String name, String description, MedicationGroupColor color) {
        this(name, description, color, null);
    }
}
