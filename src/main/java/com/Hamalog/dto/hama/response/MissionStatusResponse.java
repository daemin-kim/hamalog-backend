package com.Hamalog.dto.hama.response;

import com.Hamalog.domain.hama.MissionCode;
import com.Hamalog.domain.hama.MissionDefinition;
import com.Hamalog.domain.hama.MissionStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "오늘의 미션")
public record MissionStatusResponse(
        @Schema(description = "미션 코드 (ATTENDANCE, DOSE_ALL_RECORDED, MOOD_RECORDED)", example = "DOSE_ALL_RECORDED")
        MissionCode code,

        @Schema(description = "미션 이름", example = "오늘 약 기록")
        String title,

        @Schema(description = "보상 코인", example = "10")
        int reward,

        @Schema(description = "TODO 미완료 / DONE 오늘 달성", example = "TODO")
        MissionStatus status,

        @Schema(description = "미완료 미션을 눌렀을 때 이동할 화면 키 (HOME_DOSES, MOOD_DIARY, null = 자동 달성)",
                example = "HOME_DOSES", nullable = true)
        String target
) {
    public static MissionStatusResponse of(MissionDefinition definition, MissionCode code, boolean done) {
        return new MissionStatusResponse(
                code,
                definition.getTitle(),
                definition.getReward(),
                done ? MissionStatus.DONE : MissionStatus.TODO,
                definition.getTarget()
        );
    }
}
