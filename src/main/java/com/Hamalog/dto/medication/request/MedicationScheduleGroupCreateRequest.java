package com.Hamalog.dto.medication.request;

import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.validation.MaxGraphemes;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record MedicationScheduleGroupCreateRequest(
    @NotBlank(message = "그룹 이름은 필수입니다")
    @MaxGraphemes(value = 20, message = "{medicationGroup.name.size}")
    @Schema(description = "그룹 이름 (1~20자)", example = "영양제")
    String name,

    @MaxGraphemes(value = 100, message = "{medicationGroup.description.size}")
    @Schema(description = "설명 (선택, 0~100자)", example = "아침 식후")
    String description,

    @Schema(description = "그룹 색 키 (RED·ORANGE·YELLOW·GREEN·TEAL·BLUE·PURPLE·PINK). 생략하면 아직 안 쓴 색을 자동으로 고른다",
            example = "GREEN")
    MedicationGroupColor color,

    @Size(max = 100, message = "한 번에 넣을 수 있는 약은 100개까지입니다")
    @Schema(description = "그룹에 넣을 내 약(스케줄) ID (선택). 다른 그룹에 있던 약은 이 그룹으로 옮겨진다", example = "[101, 102]")
    List<@NotNull Long> scheduleIds
) {
    /** 하위 호환·테스트용 (약 지정 없음) */
    public MedicationScheduleGroupCreateRequest(String name, String description, MedicationGroupColor color) {
        this(name, description, color, null);
    }
}
