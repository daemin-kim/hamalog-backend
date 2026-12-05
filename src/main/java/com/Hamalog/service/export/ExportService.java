package com.Hamalog.service.export;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 내 데이터 내보내기 (개인정보 이동권) - 요청 스레드에서 검증·실행 자리 확보, 본문은 스트리밍.
 *
 * <p>JSON (형식 2.0, {@link ExportJsonWriter}): 회원·동의·알림 설정·복약 스케줄(복용 시각 포함, 삭제·변경된 시각 포함)·그룹·
 * 복약 기록(회차 날짜·예정 시각·상태)·마음 일기 전체·증상 기록 전체·직접 입력 증상·수면 기록.
 * CSV (진료용, {@link ExportCsvWriter}): 기간 안의 회차를 회차 날짜·예정 시각 순으로.
 *
 * <p>응답이 커져도 메모리에 전부 올리지 않는다 - 큰 목록은 조각씩 읽어 바로 쓴다. 동시에 도는 내보내기는
 * {@link ExportConcurrencyLimiter} 가 묶는다 (회원당 1개, 서버 전체 몇 개). 여기서 던지는 오류(404·400·429·503)는 본문을 쓰기
 * 전이라 표준 에러 응답이 된다 - 앞부분(회원·스케줄 등 크기가 정해진 부분)도 여기서 읽는다. 트랜잭션은 이 클래스가 아니라
 * 쓰는 쪽이 조각마다 짧게 연다.
 */
@Service
@RequiredArgsConstructor
public class ExportService {

    /** 진료용 CSV 기간 상한 (양 끝 포함 일수) */
    public static final int MAX_CSV_DAYS = 366;

    private final ExportConcurrencyLimiter limiter;
    private final ExportJsonWriter jsonWriter;
    private final ExportCsvWriter csvWriter;
    private final Clock clock;

    /**
     * 전체 데이터 JSON 내보내기를 준비한다.
     *
     * @throws CustomException 회원이 없으면 MEMBER_NOT_FOUND
     * @throws com.Hamalog.exception.DetailedCustomException 같은 회원이 내보내는 중이면 429, 서버 한도면 503
     */
    public ExportStream openAllDataJson(Long memberId, JsonLayout layout) {
        ExportPermit permit = limiter.acquire(memberId);
        try {
            // 회원 없음 등 CustomException 은 그대로 (예전에는 전부 500 INTERNAL_ERROR 로 감쌌다)
            ExportJsonWriter.Head head = jsonWriter.prepare(memberId, LocalDateTime.now(clock));
            return new ExportStream(permit, out -> jsonWriter.write(head, layout, out));
        } catch (RuntimeException e) {
            permit.close();
            throw e;
        }
    }

    /**
     * 진료용 복약 CSV 내보내기를 준비한다 - 기간 [startDate, endDate] 의 회차, 회차 날짜·예정 시각 순.
     *
     * @throws CustomException 시작일이 종료일보다 늦거나 {@value #MAX_CSV_DAYS}일을 넘으면 INVALID_QUERY_RANGE
     */
    public ExportStream openMedicationRecordsCsv(Long memberId, LocalDate startDate, LocalDate endDate) {
        // 기간은 양 끝 포함 최대 366일 (앱의 '1년 안' 과 같음) - 날짜마다 회차를 펼치므로 묶는다 (예전에는 무제한)
        if (startDate.isAfter(endDate) || ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_CSV_DAYS) {
            throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
        }
        ExportPermit permit = limiter.acquire(memberId);
        try {
            ExportCsvWriter.Plan plan = csvWriter.prepare(memberId, startDate, endDate, LocalDateTime.now(clock));
            return new ExportStream(permit, out -> csvWriter.write(plan, out));
        } catch (RuntimeException e) {
            permit.close();
            throw e;
        }
    }
}
