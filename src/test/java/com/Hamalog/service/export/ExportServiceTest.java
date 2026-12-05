package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.DetailedCustomException;
import com.Hamalog.exception.ErrorCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 내보내기 준비 (요청 스레드): 검증·실행 자리 확보 → 본문 쓰기는 나중에
 */
@DisplayName("ExportService 테스트")
class ExportServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final ExportJsonWriter jsonWriter = mock(ExportJsonWriter.class);
    private final ExportCsvWriter csvWriter = mock(ExportCsvWriter.class);
    private final ExportConcurrencyLimiter limiter = new ExportConcurrencyLimiter(3);
    private final ExportJsonWriter.Head head = mock(ExportJsonWriter.Head.class);
    private ExportService exportService;

    @BeforeEach
    void setUp() {
        exportService = new ExportService(limiter, jsonWriter, csvWriter, Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
        when(jsonWriter.prepare(MEMBER_ID, NOW)).thenReturn(head);
    }

    @Test
    @DisplayName("JSON: 자리를 잡고 앞부분을 지금 시각으로 읽은 뒤, 본문은 그 앞부분으로 쓰고, 닫으면 자리를 돌려준다")
    void jsonStream() throws IOException {
        ExportStream stream = exportService.openAllDataJson(MEMBER_ID, JsonLayout.PRETTY);
        assertThat(limiter.isRunning(MEMBER_ID)).isTrue();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        stream.close();

        verify(jsonWriter).write(head, JsonLayout.PRETTY, out);
        assertThat(stream.isClosed()).isTrue();
        assertThat(limiter.isRunning(MEMBER_ID)).isFalse();
    }

    @Test
    @DisplayName("JSON: 회원이 없으면 MEMBER_NOT_FOUND 그대로 (500 으로 감싸지 않음), 자리는 바로 돌려준다")
    void memberNotFoundReleasesPermit() {
        when(jsonWriter.prepare(MEMBER_ID, NOW)).thenThrow(new CustomException(ErrorCode.MEMBER_NOT_FOUND));

        assertThatThrownBy(() -> exportService.openAllDataJson(MEMBER_ID, JsonLayout.COMPACT))
                .isInstanceOf(CustomException.class).extracting("errorCode").isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThat(limiter.isRunning(MEMBER_ID)).isFalse();
    }

    @Test
    @DisplayName("같은 회원이 내보내는 중이면 JSON·CSV 모두 429")
    void inProgress() {
        exportService.openAllDataJson(MEMBER_ID, JsonLayout.COMPACT);

        assertThatThrownBy(() -> exportService.openAllDataJson(MEMBER_ID, JsonLayout.PRETTY))
                .isInstanceOf(DetailedCustomException.class).extracting("errorCode").isEqualTo(ErrorCode.EXPORT_IN_PROGRESS);
        assertThatThrownBy(() -> exportService.openMedicationRecordsCsv(MEMBER_ID, NOW.toLocalDate(), NOW.toLocalDate()))
                .isInstanceOf(DetailedCustomException.class).extracting("errorCode").isEqualTo(ErrorCode.EXPORT_IN_PROGRESS);
    }

    @Test
    @DisplayName("CSV: 시작일 > 종료일·367일은 400 INVALID_QUERY_RANGE (자리를 잡지 않음), 366일은 된다")
    void csvRange() throws IOException {
        LocalDate end = LocalDate.of(2026, 11, 29);
        assertThatThrownBy(() -> exportService.openMedicationRecordsCsv(MEMBER_ID, end, end.minusDays(1)))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_QUERY_RANGE);
        assertThatThrownBy(() -> exportService.openMedicationRecordsCsv(MEMBER_ID, end.minusDays(366), end))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_QUERY_RANGE);
        assertThat(limiter.isRunning(MEMBER_ID)).isFalse();

        ExportCsvWriter.Plan plan = new ExportCsvWriter.Plan(MEMBER_ID, end.minusDays(365), end, NOW, List.of());
        when(csvWriter.prepare(MEMBER_ID, end.minusDays(365), end, NOW)).thenReturn(plan);
        ExportStream stream = exportService.openMedicationRecordsCsv(MEMBER_ID, end.minusDays(365), end);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);

        verify(csvWriter).write(plan, out);
    }

    @Test
    @DisplayName("CSV: 스케줄을 읽다 실패하면(DB 장애) 예외 그대로, 자리는 바로 돌려준다")
    void csvPrepareFailureReleasesPermit() {
        when(csvWriter.prepare(any(), any(), any(), any())).thenThrow(new IllegalStateException("db"));

        assertThatThrownBy(() -> exportService.openMedicationRecordsCsv(MEMBER_ID, NOW.toLocalDate(), NOW.toLocalDate()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(limiter.isRunning(MEMBER_ID)).isFalse();
    }

    @Test
    @DisplayName("본문 쓰기가 실패해도 닫으면 자리를 돌려준다")
    void failedWriteStillReleasesOnClose() throws IOException {
        doThrow(new IOException("broken pipe")).when(csvWriter).write(any(), any());
        ExportStream stream = exportService.openMedicationRecordsCsv(MEMBER_ID, NOW.toLocalDate(), NOW.toLocalDate());

        try (stream) {
            assertThatThrownBy(() -> stream.writeTo(new ByteArrayOutputStream())).isInstanceOf(IOException.class);
        }

        assertThat(limiter.isRunning(MEMBER_ID)).isFalse();
    }
}
