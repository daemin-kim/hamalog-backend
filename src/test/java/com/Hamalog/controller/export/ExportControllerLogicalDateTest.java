package com.Hamalog.controller.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.service.export.ExportService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/**
 * 내보내기의 '오늘' = 앱의 하루(04:00 기준 논리적 날짜) - 새벽 1시에 받아도 전날 날짜 (예전에는 달력 날짜)
 */
@DisplayName("내보내기 파일 이름·기본 기간의 오늘은 04:00 기준")
class ExportControllerLogicalDateTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    /** 11-30 01:30 = 논리적 날짜 11-29 */
    private static final Clock EARLY_MORNING = Clock.fixed(
            LocalDateTime.of(2026, 11, 30, 1, 30).atZone(ZONE).toInstant(), ZONE);
    private static final LocalDate LOGICAL_TODAY = LocalDate.of(2026, 11, 29);

    private final ExportService exportService = mock(ExportService.class);
    private final ExportController controller = new ExportController(exportService, EARLY_MORNING);

    @Test
    @DisplayName("CSV: 기간을 생략하면 끝 날 = 논리적 오늘, 시작 = 그 3개월 전, 파일 이름도 같은 날짜")
    void csvDefaultsUseLogicalToday() {
        LocalDate start = LOGICAL_TODAY.minusMonths(3);
        when(exportService.exportMedicationRecordsAsCsv(1L, start, LOGICAL_TODAY)).thenReturn("header\n");

        ResponseEntity<byte[]> response = controller.exportMedicationRecordsCsv(1L, null, null);

        verify(exportService).exportMedicationRecordsAsCsv(1L, start, LOGICAL_TODAY);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .contains("hamalog-medication-records_" + start + "_" + LOGICAL_TODAY + ".csv");
    }

    @Test
    @DisplayName("전체 기록 JSON 파일 이름의 날짜 = 논리적 오늘")
    void jsonFilenameUsesLogicalToday() {
        when(exportService.exportAsJson(1L)).thenReturn("{}");

        ResponseEntity<byte[]> response = controller.downloadMyDataAsJson(1L);

        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .contains("hamalog-all-records_" + LOGICAL_TODAY + ".json");
    }
}
