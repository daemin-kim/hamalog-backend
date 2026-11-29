package com.Hamalog.dto.medication.response;

import com.Hamalog.domain.medication.AlarmType;
import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

@Schema(description = "복약 스케줄 응답 데이터")
public record MedicationScheduleResponse(
        @Schema(description = "복약 스케줄 ID", example = "101")
        Long medicationScheduleId,

        @Schema(description = "회원 ID", example = "1")
        Long memberId,

        @Schema(description = "약 이름", example = "혈압약")
        String name,

        @Schema(description = "병원 이름", example = "서울중앙병원")
        String hospitalName,

        @Schema(description = "처방 날짜", example = "2025-08-01")
        LocalDate prescriptionDate,

        @Schema(description = "메모", example = "식후 30분")
        String memo,

        @Schema(description = "복용 시작일", example = "2025-08-02")
        LocalDate startOfAd,

        @Schema(description = "처방 일수", example = "30")
        Integer prescriptionDays,

        @Schema(description = "1일 복용 횟수", example = "1")
        Integer perDay,

        @Schema(description = "알람 타입", example = "VIBE")
        AlarmType alarmType,
        @Schema(description = "복용 중 여부 (false = 복용을 끝낸 약, 기록은 보존)", example = "true")
        Boolean isActive,
        @Schema(description = "약 사진 등록 여부 (true 면 /medication-schedule/{id}/image 로 조회)", example = "true")
        boolean hasImage,
        @Schema(description = "복용 종료 예정일 (startOfAd + prescriptionDays - 1)", example = "2025-08-31")
        LocalDate endDate,
        @Schema(description = "속한 복약 그룹 ID (없으면 null)", example = "3", nullable = true)
        Long groupId,
        @Schema(description = "속한 복약 그룹 이름 (없으면 null)", example = "영양제", nullable = true)
        String groupName,
        @Schema(description = "속한 복약 그룹 색 키 (없으면 null)", example = "GREEN", nullable = true)
        MedicationGroupColor groupColor,
        @Schema(description = "등록 일시 (예전 데이터는 null) — '기존 약 고르기' 최신순 정렬용", example = "2026-11-29T10:00:00",
                nullable = true)
        java.time.LocalDateTime createdAt,
        @Schema(description = "사진 버전 — 사진을 바꿀 때마다 달라진다. 이미지 캐시 키로 쓴다 (사진 없으면 null)",
                example = "f18fa579-c0c7-4058-b033-17ce3ba59591.png", nullable = true)
        String imageVersion
) {
    /** 그룹 필드 없는 생성자 (하위 호환·테스트용, 그룹 필드는 null) */
    public MedicationScheduleResponse(Long medicationScheduleId, Long memberId, String name, String hospitalName,
                                      LocalDate prescriptionDate, String memo, LocalDate startOfAd,
                                      Integer prescriptionDays, Integer perDay, AlarmType alarmType,
                                      Boolean isActive, boolean hasImage, LocalDate endDate) {
        this(medicationScheduleId, memberId, name, hospitalName, prescriptionDate, memo, startOfAd,
                prescriptionDays, perDay, alarmType, isActive, hasImage, endDate, null, null, null, null, null);
    }

    /** 그룹 정보 없이 (그룹을 모르는 호출처·하위 호환). 그룹 필드는 null */
    public static MedicationScheduleResponse from(MedicationSchedule medicationSchedule) {
        return from(medicationSchedule, null);
    }

    /**
     * @param group 이 스케줄의 그룹 (없으면 null). 목록은 MedicationScheduleGroupService.findGroupsBySchedules 로 한 번에 구한다
     */
    public static MedicationScheduleResponse from(MedicationSchedule medicationSchedule, ScheduleGroupProjection group) {
        return new MedicationScheduleResponse(
                medicationSchedule.getMedicationScheduleId(),
                medicationSchedule.getMember().getMemberId(),
                medicationSchedule.getName(),
                medicationSchedule.getHospitalName(),
                medicationSchedule.getPrescriptionDate(),
                medicationSchedule.getMemo(),
                medicationSchedule.getStartOfAd(),
                medicationSchedule.getPrescriptionDays(),
                medicationSchedule.getPerDay(),
                medicationSchedule.getAlarmType(),
                medicationSchedule.getIsActive(),
                medicationSchedule.hasImage(),
                medicationSchedule.getEndDate(),
                group != null ? group.groupId() : null,
                group != null ? group.groupName() : null,
                group != null ? group.groupColor() : null,
                medicationSchedule.getCreatedAt(),
                // 저장 파일 이름(업로드마다 새 UUID)이 곧 버전이다
                medicationSchedule.hasImage() ? medicationSchedule.getImagePath() : null
        );
    }
}