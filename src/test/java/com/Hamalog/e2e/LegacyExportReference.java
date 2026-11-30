package com.Hamalog.e2e;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.medication.DoseStatus;
import com.Hamalog.domain.medication.MedicationDose;
import com.Hamalog.domain.medication.MedicationRecord;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationScheduleGroup;
import com.Hamalog.domain.medication.MedicationTime;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.member.MemberConsent;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.export.ExportDataResponse;
import com.Hamalog.dto.export.ExportDataResponse.*;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.medication.MedicationDoseReader;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;

/**
 * 골든 테스트 기준: 스트리밍으로 바꾸기 전(2026-11-30, 822e7eb)의 ExportService 를 그대로 옮긴 것.
 * 새 스트리밍 응답이 이 구현의 응답과 바이트까지 같은지 비교한다 (호출하는 쪽이 읽기 전용 트랜잭션으로 감싼다). 고치지 말 것.
 *
 * <p>(이하 예전 설명) 내 데이터 내보내기 (개인정보 이동권)
 *
 * <p>JSON (형식 2.0): 회원·동의·알림 설정·복약 스케줄(복용 시각 포함, 삭제·변경된 시각 포함)·그룹·복약 기록(회차 날짜·예정 시각·상태)·
 * 마음 일기 전체·증상 기록 전체·직접 입력 증상·수면 기록. 예전에는 일기 최근 1년·증상 최근 1000건만, 수면·직접 입력 증상·동의·그룹·
 * 회차 상태는 빠져 있었다. 큰 목록은 {@value #PAGE_SIZE}건씩 나눠 읽는다 (한 번에 전부 올리지 않음).
 *
 * <p>CSV (진료용): 기간 안의 <b>회차</b>를 회차 날짜(04:00 기준 논리적 날짜)·예정 시각 순으로 - 먹음·늦게 먹음·안 먹음·놓침 모두.
 * 예전에는 실제 복용 시각의 달력 날짜로 걸러 새벽 회차가 다른 날로 갔고, 안 먹음 기록이 빠졌고, 순서가 없었다.
 */
class LegacyExportReference {

    private static final String FORMAT_VERSION = "2.0";
    private static final int PAGE_SIZE = 500;
    /** 진료용 CSV 기간 상한 (양 끝 포함 일수) */
    private static final int MAX_CSV_DAYS = 366;
    static final String CSV_HEADER = "날짜,예정 시각,약 이름,상태,복용 시각\n";
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final MemberRepository memberRepository;
    private final MedicationScheduleRepository scheduleRepository;
    private final MedicationRecordRepository recordRepository;
    private final MoodDiaryRepository moodDiaryRepository;
    private final SideEffectRecordRepository sideEffectRecordRepository;
    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final SideEffectRepository sideEffectRepository;
    private final SleepRecordRepository sleepRecordRepository;
    private final MemberConsentRepository memberConsentRepository;
    private final NotificationSettingsRepository notificationSettingsRepository;
    private final MedicationScheduleGroupRepository groupRepository;
    private final MedicationScheduleMedicationScheduleGroupRepository groupLinkRepository;
    private final MedicationDoseReader medicationDoseReader;
    private final DosePolicy dosePolicy;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** 테스트 사본이라 Lombok 없이 (예전 @RequiredArgsConstructor 와 같은 순서) */
    LegacyExportReference(
            MemberRepository memberRepository,
            MedicationScheduleRepository scheduleRepository,
            MedicationRecordRepository recordRepository,
            MoodDiaryRepository moodDiaryRepository,
            SideEffectRecordRepository sideEffectRecordRepository,
            SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository,
            SideEffectRepository sideEffectRepository,
            SleepRecordRepository sleepRecordRepository,
            MemberConsentRepository memberConsentRepository,
            NotificationSettingsRepository notificationSettingsRepository,
            MedicationScheduleGroupRepository groupRepository,
            MedicationScheduleMedicationScheduleGroupRepository groupLinkRepository,
            MedicationDoseReader medicationDoseReader,
            DosePolicy dosePolicy,
            ObjectMapper objectMapper,
            Clock clock) {
        this.memberRepository = memberRepository;
        this.scheduleRepository = scheduleRepository;
        this.recordRepository = recordRepository;
        this.moodDiaryRepository = moodDiaryRepository;
        this.sideEffectRecordRepository = sideEffectRecordRepository;
        this.sideEffectSideEffectRecordRepository = sideEffectSideEffectRecordRepository;
        this.sideEffectRepository = sideEffectRepository;
        this.sleepRecordRepository = sleepRecordRepository;
        this.memberConsentRepository = memberConsentRepository;
        this.notificationSettingsRepository = notificationSettingsRepository;
        this.groupRepository = groupRepository;
        this.groupLinkRepository = groupLinkRepository;
        this.medicationDoseReader = medicationDoseReader;
        this.dosePolicy = dosePolicy;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 사용자의 모든 데이터 내보내기 (JSON 형식)
     */
    public ExportDataResponse exportAllData(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);

        List<MedicationSchedule> schedules = scheduleRepository.findAllWithTimesByMemberId(memberId);
        Map<Long, MedicationSchedule> scheduleById = schedules.stream()
                .collect(Collectors.toMap(MedicationSchedule::getMedicationScheduleId, Function.identity(),
                        (a, b) -> a, LinkedHashMap::new));
        Map<Long, Long> groupBySchedule = schedules.isEmpty() ? Map.of()
                : groupLinkRepository.findGroupsByScheduleIds(scheduleById.keySet()).stream()
                        .collect(Collectors.toMap(ScheduleGroupProjection::scheduleId, ScheduleGroupProjection::groupId,
                                (a, b) -> a));

        ExportDataResponse response = new ExportDataResponse(
                new ExportMeta(now, "JSON", FORMAT_VERSION),
                memberData(member),
                memberConsentRepository.findByMember_MemberId(memberId).map(LegacyExportReference::consentData).orElse(null),
                notificationSettingsRepository.findByMember_MemberId(memberId).map(NotificationSettingsResponse::from)
                        .orElse(null),
                schedules.stream().map(s -> scheduleData(s, groupBySchedule.get(s.getMedicationScheduleId()))).toList(),
                groupData(memberId, groupBySchedule),
                recordData(memberId, scheduleById, now),
                diaryData(memberId),
                sideEffectData(memberId),
                sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId).stream()
                        .sorted(Comparator.comparing(SideEffect::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                        .map(s -> new CustomSideEffectExportData(s.getSideEffectId(), s.getName(), s.getCreatedAt()))
                        .toList(),
                sleepData(memberId));

        return response;
    }

    /**
     * JSON 형식으로 변환 (앱 응답과 같은 ObjectMapper - 날짜는 ISO 문자열)
     */
    public String exportAsJson(Long memberId) {
        // 회원 없음 등 CustomException 은 그대로 (예전에는 전부 500 INTERNAL_ERROR 로 감쌌다)
        ExportDataResponse data = exportAllData(memberId);
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new CustomException(ErrorCode.INTERNAL_SERVER_ERROR, e);
        }
    }

    /**
     * CSV 형식으로 복약 회차 내보내기 (의사 상담용) - 기간 [startDate, endDate] 의 회차, 회차 날짜·예정 시각 순.
     * 아직 오지 않은 회차와 기록하지 않은 등록 전 회차(D44)는 뺀다.
     */
    public String exportMedicationRecordsAsCsv(Long memberId, LocalDate startDate, LocalDate endDate) {
        // 기간은 양 끝 포함 최대 366일 (앱의 '1년 안' 과 같음) - 날짜마다 회차를 펼치므로 묶는다 (예전에는 무제한)
        if (startDate.isAfter(endDate) || ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_CSV_DAYS) {
            throw new CustomException(ErrorCode.INVALID_QUERY_RANGE);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = DosePolicy.logicalDateOf(now);
        LocalDate to = endDate.isAfter(today) ? today : endDate;

        StringBuilder csv = new StringBuilder(CSV_HEADER);
        if (startDate.isAfter(to)) {
            return csv.toString();
        }
        for (MedicationDose dose : medicationDoseReader.readDoses(memberId, startDate, to, now)) {
            String status = csvStatus(dose.status());
            if (status == null) {
                continue;
            }
            MedicationRecord record = dose.record();
            String takenAt = record != null && record.isTaken() && record.getRealTakeTime() != null
                    ? record.getRealTakeTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ')
                    : "";
            csv.append(dose.date()).append(',')
                    .append(dose.time().getTakeTime().format(HH_MM)).append(',')
                    .append(escapeCsv(dose.schedule().getName())).append(',')
                    .append(status).append(',')
                    .append(takenAt).append('\n');
        }
        return csv.toString();
    }

    // ========== JSON 구성 ==========

    private static MemberExportData memberData(Member member) {
        return new MemberExportData(
                member.getMemberId(),
                member.getLoginId(),
                member.getAccountType() != null ? member.getAccountType().name() : null,
                member.getName(),
                member.getNickName(),
                member.getPhoneNumber(),
                member.getBirth(),
                member.getEmail(),
                member.getCreatedAt());
    }

    private static ConsentExportData consentData(MemberConsent consent) {
        return new ConsentExportData(
                consent.getTermsVersion(),
                consent.getTermsAgreedAt(),
                consent.getAgeOver14AgreedAt(),
                consent.getTermsOfServiceAgreedAt(),
                consent.getPrivacyPolicyAgreedAt(),
                consent.getSensitiveInfoAgreedAt(),
                consent.getNightNotificationAgreedAt(),
                consent.getMarketingAgreedAt(),
                consent.getMarketingThirdPartyAgreedAt());
    }

    private static MedicationScheduleExportData scheduleData(MedicationSchedule s, Long groupId) {
        List<MedicationTimeExportData> times = s.getMedicationTimes().stream()
                .sorted(Comparator.comparing(MedicationTime::getMedicationTimeId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(t -> new MedicationTimeExportData(
                        t.getMedicationTimeId(), t.getTakeTime(), t.getEffectiveFrom(), t.getDeletedAt(), t.getCreatedAt()))
                .toList();
        return new MedicationScheduleExportData(
                s.getMedicationScheduleId(),
                s.getName(),
                s.getHospitalName(),
                s.getPrescriptionDate(),
                s.getMemo(),
                s.getStartOfAd(),
                s.getPrescriptionDays(),
                s.getPerDay(),
                s.getAlarmType() != null ? s.getAlarmType().name() : null,
                s.getIsActive(),
                s.getFinishedAt(),
                s.getCreatedAt(),
                s.hasImage(),
                groupId,
                times);
    }

    private List<MedicationGroupExportData> groupData(Long memberId, Map<Long, Long> groupBySchedule) {
        Map<Long, List<Long>> schedulesByGroup = new HashMap<>();
        groupBySchedule.forEach((scheduleId, groupId) ->
                schedulesByGroup.computeIfAbsent(groupId, id -> new ArrayList<>()).add(scheduleId));
        List<MedicationScheduleGroup> groups = new ArrayList<>(groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId));
        java.util.Collections.reverse(groups);
        return groups.stream()
                .map(g -> new MedicationGroupExportData(
                        g.getMedicationScheduleGroupId(),
                        g.getName(),
                        g.getDescription(),
                        g.getColor() != null ? g.getColor().name() : null,
                        g.getCreatedAt(),
                        schedulesByGroup.getOrDefault(g.getMedicationScheduleGroupId(), List.of()).stream().sorted().toList()))
                .toList();
    }

    private List<MedicationRecordExportData> recordData(
            Long memberId, Map<Long, MedicationSchedule> scheduleById, LocalDateTime now) {
        List<MedicationRecordExportData> rows = new ArrayList<>();
        Pageable page = PageRequest.of(0, PAGE_SIZE);
        Slice<MedicationRecord> slice;
        do {
            slice = recordRepository.findForExportByMemberId(memberId, page);
            for (MedicationRecord r : slice) {
                MedicationSchedule schedule = scheduleById.get(r.getMedicationSchedule().getMedicationScheduleId());
                MedicationTime time = r.getMedicationTime();
                LocalDateTime plannedAt = r.getScheduledDate() != null
                        ? DosePolicy.plannedAt(r.getScheduledDate(), time.getTakeTime()) : null;
                String status = plannedAt != null ? dosePolicy.resolveStatus(plannedAt, r, now).name() : null;
                rows.add(new MedicationRecordExportData(
                        r.getMedicationRecordId(),
                        r.getMedicationSchedule().getMedicationScheduleId(),
                        schedule != null ? schedule.getName() : null,
                        time.getMedicationTimeId(),
                        r.getScheduledDate(),
                        plannedAt,
                        status,
                        r.getIsTakeMedication(),
                        r.getRealTakeTime()));
            }
            page = slice.nextPageable();
        } while (slice.hasNext());
        return rows;
    }

    private List<MoodDiaryExportData> diaryData(Long memberId) {
        List<MoodDiaryExportData> rows = new ArrayList<>();
        Pageable page = PageRequest.of(0, PAGE_SIZE);
        Slice<MoodDiary> slice;
        do {
            slice = moodDiaryRepository.findByMember_MemberIdOrderByDiaryDateAsc(memberId, page);
            for (MoodDiary d : slice) {
                String content = d.getDiaryType() == DiaryType.FREE_FORM ? d.getFreeContent()
                        : d.getDiaryType() == DiaryType.TEMPLATE
                                ? String.join("\n", nullSafe(d.getTemplateAnswer1()), nullSafe(d.getTemplateAnswer2()),
                                        nullSafe(d.getTemplateAnswer3()), nullSafe(d.getTemplateAnswer4()))
                                : null;
                rows.add(new MoodDiaryExportData(
                        d.getMoodDiaryId(), d.getDiaryDate(), d.getMoodType().name(), d.getDiaryType().name(), content,
                        d.getTemplateAnswer1(), d.getTemplateAnswer2(), d.getTemplateAnswer3(), d.getTemplateAnswer4(),
                        d.getFreeContent(), d.getCreatedAt()));
            }
            page = slice.nextPageable();
        } while (slice.hasNext());
        return rows;
    }

    private List<SideEffectRecordExportData> sideEffectData(Long memberId) {
        List<SideEffectRecordExportData> rows = new ArrayList<>();
        Pageable page = PageRequest.of(0, PAGE_SIZE);
        Slice<SideEffectRecord> slice;
        do {
            slice = sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtAsc(memberId, page);
            List<Long> ids = slice.getContent().stream().map(SideEffectRecord::getSideEffectRecordId).toList();
            Map<Long, List<SideEffectSideEffectRecord>> itemsByRecord = ids.isEmpty() ? Map.of()
                    : sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(ids).stream()
                            .collect(Collectors.groupingBy(item -> item.getSideEffectRecord().getSideEffectRecordId()));
            for (SideEffectRecord r : slice) {
                List<SideEffectSideEffectRecord> items = itemsByRecord.getOrDefault(r.getSideEffectRecordId(), List.of());
                rows.add(new SideEffectRecordExportData(
                        r.getSideEffectRecordId(),
                        r.getCreatedAt(),
                        items.stream().map(i -> i.getSideEffect().getName() + "(심각도: " + i.getDegree() + ")").toList(),
                        r.getLinkedMedicationSchedule() != null
                                ? r.getLinkedMedicationSchedule().getMedicationScheduleId() : null,
                        items.stream().map(i -> new SideEffectItemExportData(
                                i.getSideEffect().getSideEffectId(),
                                i.getSideEffect().getName(),
                                i.getSideEffect().getCategory() != null ? i.getSideEffect().getCategory().name() : null,
                                i.getSideEffect().isCustom(),
                                i.getDegree())).toList()));
            }
            page = slice.nextPageable();
        } while (slice.hasNext());
        return rows;
    }

    private List<SleepRecordExportData> sleepData(Long memberId) {
        List<SleepRecordExportData> rows = new ArrayList<>();
        Pageable page = PageRequest.of(0, PAGE_SIZE);
        Slice<SleepRecord> slice;
        do {
            slice = sleepRecordRepository.findByMember_MemberIdOrderByRecordDateAsc(memberId, page);
            for (SleepRecord s : slice) {
                rows.add(new SleepRecordExportData(s.getSleepRecordId(), s.getRecordDate(), s.getSleepAt(), s.getWakeAt(),
                        s.getDurationMinutes(), s.getRefreshed()));
            }
            page = slice.nextPageable();
        } while (slice.hasNext());
        return rows;
    }

    /** CSV 상태 (null 이면 그 회차는 내보내지 않음) */
    private static String csvStatus(DoseStatus status) {
        return switch (status) {
            case TAKEN -> "복용";
            case TAKEN_LATE -> "늦게 복용";
            case SKIPPED -> "안 먹음";
            case MISSED -> "놓침";
            case DUE -> "기록 전";
            case UPCOMING, BEFORE_REGISTRATION -> null;
        };
    }

    private String nullSafe(String str) {
        return str != null ? str : "";
    }

    /**
     * CSV 셀 값. 사용자가 입력한 값(약 이름 등)이 = + - @ 탭 CR 로 시작하면 앞에 ' 를 붙여 스프레드시트가 수식으로
     * 실행하지 않게 한다 (CSV/수식 주입, OWASP). 쉼표·따옴표·줄바꿈이 있으면 따옴표로 감싼다.
     */
    static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        String cell = value;
        if (!cell.isEmpty() && "=+-@\t\r".indexOf(cell.charAt(0)) >= 0) {
            cell = "'" + cell;
        }
        if (cell.contains(",") || cell.contains("\"") || cell.contains("\n") || cell.contains("\r")) {
            return "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
    }
}
