package com.Hamalog.controller.export;

import com.Hamalog.config.ApiVersion;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.dto.export.ExportDataResponse;
import com.Hamalog.security.annotation.CurrentMemberId;
import com.Hamalog.service.export.ExportService;
import com.Hamalog.service.export.ExportStream;
import com.Hamalog.service.export.JsonLayout;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 데이터 내보내기 Controller
 *
 * 사용자 데이터를 JSON 또는 CSV 형식으로 내보내는 기능을 제공합니다. 본문은 스트리밍이라 {@code Content-Length} 가 없다
 * ({@code Transfer-Encoding: chunked}). 회원당 동시에 1개, 서버 전체 몇 개까지만 만든다 (429·503 + Retry-After).
 * 검증·실행 자리·앞부분(회원·스케줄) 읽기가 끝난 뒤 상태·헤더를 보내고 본문을 쓴다 ({@link ExportStreamResponder}).
 */
@Tag(name = "Export API", description = "데이터 내보내기 API (JSON, CSV)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(ApiVersion.EXPORT)
@RequiredArgsConstructor
@Slf4j
public class ExportController {

    private final ExportService exportService;
    private final ExportStreamResponder streamResponder;
    private final Clock clock;

    @Operation(summary = "내 데이터 내보내기 (JSON 객체)",
            description = "현재 로그인한 사용자의 모든 데이터를 JSON 객체로 반환합니다 (형식 2.0, 기간·건수 제한 없음). "
                    + "회원·동의·알림 설정·복약 스케줄(복용 시각 포함)·그룹·복약 기록(회차 상태)·마음 일기·증상 기록·"
                    + "직접 입력 증상·수면 기록이 포함됩니다. 스트리밍 응답이라 Content-Length 가 없습니다 (chunked).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "내보내기 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ExportDataResponse.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content),
            @ApiResponse(responseCode = "429", description = "이 회원의 내보내기가 아직 진행 중 (EXPORT_IN_PROGRESS)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content),
            @ApiResponse(responseCode = "503", description = "동시 내보내기가 많음 (SERVICE_UNAVAILABLE)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content)
    })
    @GetMapping("/my-data")
    public ResponseEntity<StreamingResponseBody> exportMyData(
            @CurrentMemberId Long memberId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        log.info("데이터 내보내기 요청 - memberId: {}", memberId);

        ExportStream export = exportService.openAllDataJson(memberId, JsonLayout.COMPACT);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return streamResponder.respond(request, response, export, headers);
    }

    @Operation(summary = "내 데이터 JSON 파일 다운로드",
            description = "현재 로그인한 사용자의 모든 데이터를 JSON 파일로 다운로드합니다. "
                    + "스트리밍 응답이라 Content-Length 가 없습니다 (chunked).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "다운로드 성공",
                    content = @Content(mediaType = "application/json")),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content),
            @ApiResponse(responseCode = "429", description = "이 회원의 내보내기가 아직 진행 중 (EXPORT_IN_PROGRESS)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content),
            @ApiResponse(responseCode = "503", description = "동시 내보내기가 많음 (SERVICE_UNAVAILABLE)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content)
    })
    @GetMapping("/my-data/download")
    public ResponseEntity<StreamingResponseBody> downloadMyDataAsJson(
            @CurrentMemberId Long memberId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        log.info("데이터 JSON 파일 다운로드 요청 - memberId: {}", memberId);

        ExportStream export = exportService.openAllDataJson(memberId, JsonLayout.PRETTY);

        // 파일 이름에 회원 번호 등 개인정보를 넣지 않는다 (영문 — 메일·윈도우에서 한글 파일명이 깨질 수 있음, G-I7)
        // 파일 이름 날짜도 앱의 하루(04:00 기준) - 새벽 1시에 받아도 그날 기록 파일 이름
        String filename = allRecordsFilename(DosePolicy.logicalDateOf(LocalDateTime.now(clock)));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        return streamResponder.respond(request, response, export, headers);
    }

    @Operation(summary = "복약 기록 CSV 내보내기",
            description = "지정된 기간의 복약 회차를 CSV 로 내보냅니다 (의사 상담용, UTF-8 BOM). 회차 날짜(04:00 기준)·예정 시각 순, "
                    + "복용·늦게 복용·안 먹음·놓침 모두 포함. 스트리밍 응답이라 Content-Length 가 없습니다 (chunked).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "내보내기 성공",
                    content = @Content(mediaType = "text/csv")),
            @ApiResponse(responseCode = "400", description = "잘못된 날짜 형식·기간 (INVALID_QUERY_RANGE)", content = @Content),
            @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content),
            @ApiResponse(responseCode = "404", description = "회원을 찾을 수 없음", content = @Content),
            @ApiResponse(responseCode = "429", description = "이 회원의 내보내기가 아직 진행 중 (EXPORT_IN_PROGRESS)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content),
            @ApiResponse(responseCode = "503", description = "동시 내보내기가 많음 (SERVICE_UNAVAILABLE)",
                    headers = @Header(name = "Retry-After", description = "다시 시도할 때까지 기다릴 초"), content = @Content)
    })
    @GetMapping("/medication-records")
    public ResponseEntity<StreamingResponseBody> exportMedicationRecordsCsv(
            @CurrentMemberId Long memberId,
            @Parameter(description = "시작 날짜 (yyyy-MM-dd)", example = "2025-01-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "종료 날짜 (yyyy-MM-dd)", example = "2025-12-31")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        // 기본값: 최근 3개월 (끝 날 = 오늘, 04:00 기준 논리적 날짜)
        if (endDate == null) {
            endDate = DosePolicy.logicalDateOf(LocalDateTime.now(clock));
        }
        if (startDate == null) {
            startDate = endDate.minusMonths(3);
        }

        log.info("복약 기록 CSV 내보내기 요청 - memberId: {}, startDate: {}, endDate: {}",
                memberId, startDate, endDate);

        // 본문 첫 3바이트는 UTF-8 BOM (Excel 한글 호환성)
        ExportStream export = exportService.openMedicationRecordsCsv(memberId, startDate, endDate);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(medicationRecordsFilename(startDate, endDate)).build());
        return streamResponder.respond(request, response, export, headers);
    }

    /**
     * 응답을 보내기 시작한 뒤의 실패는 처리하지 않고 그대로 다시 던진다 - 다른 처리기(GlobalExceptionHandler)가 커밋된 응답에
     * 에러 JSON 을 덧붙여 정상 종료하지 않게. 처리되지 않은 예외를 받은 Tomcat 이 연결을 끊는다 ({@link ExportStreamAbortedException}).
     */
    @ExceptionHandler(ExportStreamAbortedException.class)
    void abortConnection(ExportStreamAbortedException ex) {
        throw ex;
    }

    /** 전체 기록 JSON: hamalog-all-records_2026-11-29.json */
    static String allRecordsFilename(LocalDate date) {
        return "hamalog-all-records_" + date.format(DateTimeFormatter.ISO_LOCAL_DATE) + ".json";
    }

    /** 진료용 복약 기록 CSV: hamalog-medication-records_2026-09-01_2026-11-29.csv */
    static String medicationRecordsFilename(LocalDate startDate, LocalDate endDate) {
        return "hamalog-medication-records_" + startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
                + "_" + endDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + ".csv";
    }
}
