package com.Hamalog.controller.medication;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.Hamalog.dto.medication.request.MedicationScheduleActiveRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleCreateRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleGroupAssignRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleUpdateRequest;
import com.Hamalog.dto.medication.response.MedicationScheduleListResponse;
import com.Hamalog.dto.medication.response.MedicationScheduleResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.security.annotation.RequireResourceOwnership;
import com.Hamalog.service.medication.FileStorageService;
import com.Hamalog.service.medication.MedicationScheduleGroupService;
import com.Hamalog.service.medication.MedicationScheduleService;
import com.Hamalog.validation.ValidImage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Medication Schedule API", description = "복약 스케줄 관련 CRUD API")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.MEDICATION_SCHEDULE)
@RequiredArgsConstructor
public class MedicationScheduleController {

    private final MedicationScheduleService medicationScheduleService;
    private final MedicationScheduleGroupService medicationScheduleGroupService;
    private final FileStorageService fileStorageService;

    @Operation(summary = "회원의 복약 스케줄 목록 조회",
            description = "회원 ID를 통해 해당 사용자의 모든 복약 스케줄을 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "복약 스케줄 목록 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleListResponse.class))),
            @ApiResponse(responseCode = "404", description = "회원이 존재하지 않음", content = @Content)
    })
    @GetMapping("/list/{member-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE_BY_MEMBER,
        paramName = "member-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleListResponse> getMedicationSchedules(
            @Parameter(description = "회원 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "페이지네이션 정보 (최대 100개)", required = false)
            @PageableDefault(size = 20, page = 0) Pageable pageable,
            @AuthenticationPrincipal UserDetails userDetails
    ){
        // 페이지 크기 제한 (DoS 방지)
        if (pageable.getPageSize() > 100) {
            pageable = PageRequest.of(pageable.getPageNumber(), 100, pageable.getSort());
        }

        Page<MedicationSchedule> medicationSchedules = medicationScheduleService.getMedicationSchedules(memberId, pageable);
        return ResponseEntity.ok(toListResponse(medicationSchedules));
    }

    @Operation(summary = "특정 복약 스케줄 상세 조회",
            description = "복약 스케줄 ID로 복약 스케줄 상세 정보를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "복약 스케줄 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationSchedule.class))),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @GetMapping("/{medication-schedule-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleResponse> getMedicationScheduleById(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @AuthenticationPrincipal UserDetails userDetails
    ){
        MedicationSchedule medicationSchedule = medicationScheduleService.getMedicationSchedule(medicationScheduleId);
        return ResponseEntity.ok(toResponse(medicationSchedule));
    }

    @Operation(summary = "복약 스케줄 생성",
            description = "복약 스케줄 정보를 입력받아 새 스케줄을 생성합니다. 이미지 파일은 multipart로 업로드 가능하며 선택 사항입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "복약 스케줄 생성 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 데이터", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원이 존재하지 않음", content = @Content)
    })
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE_BY_MEMBER,
        paramName = "data",
        source = RequireResourceOwnership.ParameterSource.REQUEST_BODY,
        bodyField = "memberId",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleResponse> createMedicationSchedule(
            @Parameter(description = "복약 스케줄 생성 요청 데이터", required = true)
            @RequestPart("data") @Valid MedicationScheduleCreateRequest medicationScheduleCreateRequest,

            @Parameter(description = "복약 스케줄에 첨부할 이미지 파일 (선택 사항, 최대 5MB)", required = false, content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE))
            @RequestPart(value = "image", required = false)
            @ValidImage(maxSize = 5 * 1024 * 1024)
            MultipartFile image,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        // 이전에는 image 파트를 받기만 하고 저장하지 않아 등록 직후 사진이 없었다.
        String imagePath = (image != null && !image.isEmpty()) ? fileStorageService.save(image) : null;
        if (imagePath == null && medicationScheduleCreateRequest.copyImageFromScheduleId() != null) {
            imagePath = copyImageFromOwnSchedule(medicationScheduleCreateRequest.copyImageFromScheduleId(), userDetails);
        }
        try {
            MedicationSchedule createdMedicationSchedule =
                    medicationScheduleService.createMedicationSchedule(medicationScheduleCreateRequest, imagePath);
            return ResponseEntity.status(HttpStatus.CREATED).body(MedicationScheduleResponse.from(createdMedicationSchedule));
        } catch (RuntimeException e) {
            if (imagePath != null) {
                fileStorageService.delete(imagePath); // 스케줄 생성 실패 시 고아 파일 정리
            }
            throw e;
        }
    }

    @Operation(summary = "복약 스케줄 수정",
            description = "기존 복약 스케줄을 수정합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "복약 스케줄 수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleResponse.class))),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @PutMapping("/{medication-schedule-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleResponse> updateMedicationSchedule(
            @Parameter(description = "수정할 복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,

            @Parameter(description = "복약 스케줄 수정 요청 데이터", required = true)
            @RequestBody @Valid MedicationScheduleUpdateRequest medicationScheduleUpdateRequest,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        MedicationSchedule updatedMedicationSchedule = medicationScheduleService.updateMedicationSchedule(medicationScheduleId, medicationScheduleUpdateRequest);
        return ResponseEntity.ok(toResponse(updatedMedicationSchedule));
    }

    @Operation(summary = "복용 중/복용 끝 전환",
            description = "active=false 로 '복용 끝내기'(기록·통계 보존), true 로 다시 복용합니다. 삭제와 달리 복용 기록이 남습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "전환 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleResponse.class))),
            @ApiResponse(responseCode = "403", description = "다른 회원의 스케줄", content = @Content),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @PatchMapping("/{medication-schedule-id}/active")
    public ResponseEntity<MedicationScheduleResponse> changeActive(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @Valid @RequestBody MedicationScheduleActiveRequest request
    ) {
        // 소유권 검증은 서비스 메서드의 @RequireResourceOwnership 에서 처리
        MedicationSchedule schedule = medicationScheduleService.changeActive(medicationScheduleId, request.active());
        return ResponseEntity.ok(toResponse(schedule));
    }

    @Operation(summary = "약의 복약 그룹 지정",
            description = "약(스케줄)을 내 그룹에 넣거나(groupId) 그룹에서 뺍니다(groupId=null). 한 약은 그룹 0~1개라 "
                    + "다른 그룹에 있던 약은 옮겨집니다. 내 약만 내 그룹에 넣을 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "지정 성공 (groupId·groupName·groupColor 포함)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleResponse.class))),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN: 다른 회원의 약", content = @Content),
            @ApiResponse(responseCode = "404", description = "SCHEDULE_NOT_FOUND / MEDICATION_GROUP_NOT_FOUND(없거나 남의 그룹)",
                    content = @Content)
    })
    @PutMapping("/{medication-schedule-id}/group")
    public ResponseEntity<MedicationScheduleResponse> assignGroup(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @RequestBody MedicationScheduleGroupAssignRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        if (userDetails == null) {
            throw new CustomException(ErrorCode.UNAUTHORIZED);
        }
        return ResponseEntity.ok(medicationScheduleGroupService.assignGroup(
                userDetails.getMemberId(), medicationScheduleId, request.groupId()));
    }

    @Operation(summary = "복약 스케줄 삭제",
            description = "복약 스케줄 ID를 통해 해당 스케줄을 삭제합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "복약 스케줄 삭제 성공", content = @Content),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @DeleteMapping("/{medication-schedule-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<Void> deleteMedicationSchedule(
            @Parameter(description = "삭제할 복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        medicationScheduleService.deleteMedicationSchedule(medicationScheduleId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "복약 스케줄 검색",
            description = "약 이름으로 복약 스케줄을 검색합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "검색 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleListResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "403", description = "권한 없음", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content)
    })
    @GetMapping("/search/{member-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE_BY_MEMBER,
        paramName = "member-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleListResponse> searchMedicationSchedules(
            @Parameter(description = "회원 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "검색 키워드 (약 이름)", required = true, example = "타이레놀")
            @RequestParam String keyword,
            @Parameter(description = "페이지네이션 정보 (최대 100개)", required = false)
            @PageableDefault(size = 20, page = 0) Pageable pageable,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        if (pageable.getPageSize() > 100) {
            pageable = PageRequest.of(pageable.getPageNumber(), 100, pageable.getSort());
        }

        Page<MedicationSchedule> schedules = medicationScheduleService.searchMedicationSchedules(memberId, keyword, pageable);
        return ResponseEntity.ok(toListResponse(schedules));
    }

    // ========== Image Management APIs ==========

    @Operation(summary = "복약 스케줄 이미지 조회",
            description = "복약 스케줄에 첨부된 이미지를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "이미지 조회 성공",
                    content = @Content(mediaType = "image/*")),
            @ApiResponse(responseCode = "404", description = "이미지가 존재하지 않음", content = @Content)
    })
    @GetMapping("/{medication-schedule-id}/image")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<byte[]> getScheduleImage(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String imagePath = medicationScheduleService.getScheduleImagePath(medicationScheduleId);

        if (imagePath == null || imagePath.isBlank()) {
            return ResponseEntity.notFound().build();
        }

        byte[] imageData = fileStorageService.getFile(imagePath);
        String contentType = fileStorageService.getContentType(imagePath);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + imagePath + "\"")
                .body(imageData);
    }

    @Operation(summary = "복약 스케줄 이미지 수정",
            description = "복약 스케줄에 첨부된 이미지를 새 이미지로 교체합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "이미지 수정 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleResponse.class))),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @PutMapping(value = "/{medication-schedule-id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleResponse> updateScheduleImage(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @Parameter(description = "새 이미지 파일 (최대 5MB)", required = true)
            @RequestPart("image") @ValidImage(maxSize = 5 * 1024 * 1024) MultipartFile image,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        // 순서: 새 파일 검증·저장 → DB 갱신 → (커밋 후) 이전 파일 삭제.
        // 어느 단계가 실패해도 DB 는 이전 사진을 가리키고 그 파일은 남는다 (새 파일만 정리).
        String newImagePath = fileStorageService.save(image);
        try {
            MedicationSchedule updatedSchedule =
                    medicationScheduleService.updateScheduleImage(medicationScheduleId, newImagePath);
            return ResponseEntity.ok(toResponse(updatedSchedule));
        } catch (RuntimeException e) {
            fileStorageService.delete(newImagePath);
            throw e;
        }
    }

    @Operation(summary = "복약 스케줄 이미지 삭제",
            description = "복약 스케줄에 첨부된 이미지만 삭제합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "이미지 삭제 성공", content = @Content),
            @ApiResponse(responseCode = "404", description = "복약 스케줄이 존재하지 않음", content = @Content)
    })
    @DeleteMapping("/{medication-schedule-id}/image")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE,
        paramName = "medication-schedule-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<Void> deleteScheduleImage(
            @Parameter(description = "복약 스케줄 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("medication-schedule-id") Long medicationScheduleId,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        // 파일은 DB 에서 사진을 뺀 변경이 커밋된 뒤에 지운다 (서비스)
        medicationScheduleService.removeScheduleImage(medicationScheduleId);
        return ResponseEntity.noContent().build();
    }

    // ========== Filtering API ==========

    @Operation(summary = "복약 스케줄 필터링 조회",
            description = "활성 상태로 복약 스케줄을 필터링하여 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MedicationScheduleListResponse.class)))
    })
    @GetMapping("/filter/{member-id}")
    @RequireResourceOwnership(
        resourceType = RequireResourceOwnership.ResourceType.MEDICATION_SCHEDULE_BY_MEMBER,
        paramName = "member-id",
        strategy = RequireResourceOwnership.OwnershipStrategy.DIRECT
    )
    public ResponseEntity<MedicationScheduleListResponse> getFilteredSchedules(
            @Parameter(description = "회원 ID", required = true, example = "1", in = ParameterIn.PATH)
            @PathVariable("member-id") Long memberId,
            @Parameter(description = "활성 상태 필터 (true: 활성, false: 비활성, null: 전체)")
            @RequestParam(required = false) Boolean active,
            @Parameter(description = "페이지네이션 정보 (최대 100개)")
            @PageableDefault(size = 20, page = 0) Pageable pageable,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        if (pageable.getPageSize() > 100) {
            pageable = PageRequest.of(pageable.getPageNumber(), 100, pageable.getSort());
        }

        Page<MedicationSchedule> schedules = medicationScheduleService.getMedicationSchedulesWithFilter(memberId, active, pageable);
        return ResponseEntity.ok(toListResponse(schedules));
    }

    // ========== 응답 변환 (그룹 정보는 목록당 쿼리 1번) ==========

    private MedicationScheduleResponse toResponse(MedicationSchedule schedule) {
        return MedicationScheduleResponse.from(schedule,
                medicationScheduleGroupService.findGroupOfSchedule(schedule.getMedicationScheduleId()));
    }

    private MedicationScheduleListResponse toListResponse(Page<MedicationSchedule> schedules) {
        Map<Long, ScheduleGroupProjection> groups = medicationScheduleGroupService.findGroupsBySchedules(
                schedules.getContent().stream().map(MedicationSchedule::getMedicationScheduleId).toList());
        return MedicationScheduleListResponse.from(schedules.map(
                schedule -> MedicationScheduleResponse.from(schedule, groups.get(schedule.getMedicationScheduleId()))));
    }

    /**
     * '기존 약에서 가져오기' 사진 복사 (G22). 내 스케줄만 허용하고, 원본에 사진이 없으면 사진 없이 만든다.
     */
    private String copyImageFromOwnSchedule(Long sourceScheduleId, UserDetails userDetails) {
        if (userDetails == null || !medicationScheduleService.isOwnerOfSchedule(sourceScheduleId, userDetails.getUsername())) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }
        String sourceImage = medicationScheduleService.getScheduleImagePath(sourceScheduleId);
        if (sourceImage == null || sourceImage.isBlank()) {
            return null;
        }
        try {
            return fileStorageService.copy(sourceImage);
        } catch (CustomException e) {
            if (e.getErrorCode() != ErrorCode.FILE_NOT_FOUND) {
                throw e;
            }
            // 원본 파일이 없으면(디스크에서 사라짐) 사진 없이 등록한다
            return null;
        }
    }
}
