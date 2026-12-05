package com.Hamalog.service.export;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodDiary;
import com.Hamalog.domain.medication.DosePolicy;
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
import com.Hamalog.dto.export.ExportDataResponse.ConsentExportData;
import com.Hamalog.dto.export.ExportDataResponse.CustomSideEffectExportData;
import com.Hamalog.dto.export.ExportDataResponse.ExportMeta;
import com.Hamalog.dto.export.ExportDataResponse.MedicationGroupExportData;
import com.Hamalog.dto.export.ExportDataResponse.MedicationRecordExportData;
import com.Hamalog.dto.export.ExportDataResponse.MedicationScheduleExportData;
import com.Hamalog.dto.export.ExportDataResponse.MedicationTimeExportData;
import com.Hamalog.dto.export.ExportDataResponse.MemberExportData;
import com.Hamalog.dto.export.ExportDataResponse.MoodDiaryExportData;
import com.Hamalog.dto.export.ExportDataResponse.SideEffectItemExportData;
import com.Hamalog.dto.export.ExportDataResponse.SideEffectRecordExportData;
import com.Hamalog.dto.export.ExportDataResponse.SleepRecordExportData;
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
import com.Hamalog.service.common.TransactionRunner;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;

/**
 * 전체 내보내기 JSON (형식 2.0) 을 스트림에 바로 쓴다.
 *
 * <p>필드 순서·값은 {@link com.Hamalog.dto.export.ExportDataResponse} 를 통째로 직렬화하던 예전 응답과 같다 (바이트까지 같은지
 * 골든 테스트가 확인). 다른 점은 메모리: 예전에는 모든 기록을 DTO 목록으로 만든 뒤 문자열·바이트 배열로 한 번 더 복사했고,
 * 지금은 큰 목록(복약 기록·마음 일기·증상 기록·수면 기록)을 {@value #PAGE_SIZE}건씩 읽어 바로 쓴다. 메모리에는 조각 하나만 남는다.
 *
 * <p>조각마다 짧은 읽기 전용 트랜잭션을 연다 - 엔티티는 그 조각을 DTO 로 바꾸는 동안만 영속성 컨텍스트에 있고(트랜잭션이 끝나면
 * 컨텍스트가 닫혀 분리된다), DB 커넥션은 느린 클라이언트에 쓰는 동안 잡지 않는다. 그래서 전체가 한 시점 스냅숏은 아니다:
 * 내보내는 몇 초 사이 같은 회원이 앞쪽 기록을 지우면 한 건이 빠지거나 겹칠 수 있다 (새 기록은 대개 목록 끝에 붙어 영향 없음).
 */
@Component
@Slf4j
public class ExportJsonWriter {

    static final String FORMAT_VERSION = "2.0";
    static final int PAGE_SIZE = 500;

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
    private final DosePolicy dosePolicy;
    private final TransactionRunner transactions;
    private final ObjectMapper objectMapper;
    /** 값 하나씩 쓰는 writer - 생성기의 들여쓰기 설정을 건드리지 않고, 값마다 flush 하지 않는다 */
    private final ObjectWriter valueWriter;

    public ExportJsonWriter(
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
            DosePolicy dosePolicy,
            TransactionRunner transactions,
            ObjectMapper objectMapper
    ) {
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
        this.dosePolicy = dosePolicy;
        this.transactions = transactions;
        this.objectMapper = objectMapper;
        this.valueWriter = objectMapper.writer().without(SerializationFeature.FLUSH_AFTER_WRITE_VALUE);
    }

    /**
     * 앞부분(회원·동의·알림 설정·스케줄·그룹 - 크기가 정해진 작은 부분)을 읽는다. 요청 스레드에서 응답을 보내기 전에 불러
     * 회원 없음·DB 장애가 표준 에러 응답이 되게 한다.
     *
     * @param now 내보내기 시각 (meta.exportedAt·회차 상태 기준)
     * @throws CustomException 회원이 없으면 MEMBER_NOT_FOUND
     */
    public Head prepare(Long memberId, LocalDateTime now) {
        return transactions.read(() -> readHead(memberId, now));
    }

    /**
     * 회원의 전체 데이터를 out 에 쓴다 (out 은 닫지 않는다) - {@link #prepare} 로 읽은 앞부분 + 조각씩 읽는 큰 목록.
     */
    public void write(Head head, JsonLayout layout, OutputStream out) throws IOException {
        try {
            writeAll(head, layout, out);
        } catch (JacksonIOException e) {
            // Jackson 3 은 쓰기 오류(클라이언트가 끊음 등)를 unchecked 로 감싼다 - 예전(Jackson 2)처럼 IOException 으로 알린다
            if (e.getCause() != null) {
                throw e.getCause();
            }
            throw e;
        }
    }

    private void writeAll(Head head, JsonLayout layout, OutputStream out) {
        Long memberId = head.member().memberId();
        LocalDateTime now = head.meta().exportedAt();
        JsonGenerator gen = createGenerator(layout, out);
        gen.writeStartObject();
        writeField(gen, "meta", head.meta());
        writeField(gen, "member", head.member());
        writeField(gen, "consent", head.consent());
        writeField(gen, "notificationSettings", head.notificationSettings());
        writeField(gen, "medicationSchedules", head.schedules());
        writeField(gen, "medicationGroups", head.groups());
        long records = writeSlices(gen, "medicationRecords",
                page -> recordRepository.findForExportByMemberId(memberId, page),
                slice -> recordRows(slice, head.scheduleNames(), now));
        long diaries = writeSlices(gen, "moodDiaries",
                page -> moodDiaryRepository.findByMember_MemberIdOrderByDiaryDateAsc(memberId, page),
                ExportJsonWriter::diaryRows);
        long symptoms = writeSlices(gen, "sideEffectRecords",
                page -> sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtAscSideEffectRecordIdAsc(memberId, page),
                this::sideEffectRows);
        writeField(gen, "customSideEffects", transactions.read(() -> customSideEffects(memberId)));
        long sleeps = writeSlices(gen, "sleepRecords",
                page -> sleepRecordRepository.findByMember_MemberIdOrderByRecordDateAsc(memberId, page),
                ExportJsonWriter::sleepRows);
        gen.writeEndObject();
        gen.flush();

        log.info("데이터 내보내기 완료 - memberId: {}, schedules: {}, records: {}, diaries: {}, symptoms: {}, sleeps: {}",
                memberId, head.schedules().size(), records, diaries, symptoms, sleeps);
    }

    /**
     * 예전 응답과 같은 생성기. PRETTY 는 예전처럼 문자 기반(writeValueAsString → UTF-8) - UTF-8 생성기는 이모지 같은
     * BMP 밖 문자를 다르게 쓸 수 있어 들여쓴 파일은 문자 기반을 그대로 쓴다. 끝내지 못한 JSON 을 닫아 주지 않는다
     * (중간에 실패한 파일이 완성본처럼 보이면 안 됨), out 도 닫지 않는다.
     */
    private JsonGenerator createGenerator(JsonLayout layout, OutputStream out) {
        // Jackson 3 은 생성기를 만든 뒤 설정을 바꿀 수 없다 - writer 에서 끈다
        ObjectWriter writer = (layout == JsonLayout.PRETTY ? objectMapper.writerWithDefaultPrettyPrinter() : objectMapper.writer())
                .without(StreamWriteFeature.AUTO_CLOSE_TARGET)
                .without(StreamWriteFeature.AUTO_CLOSE_CONTENT);
        return layout == JsonLayout.PRETTY
                ? writer.createGenerator(new OutputStreamWriter(out, StandardCharsets.UTF_8))
                : writer.createGenerator(out, JsonEncoding.UTF8);
    }

    private void writeField(JsonGenerator gen, String name, Object value) {
        gen.writeName(name);
        valueWriter.writeValue(gen, value);
    }

    /**
     * 큰 목록: {@value #PAGE_SIZE}건씩 (조각마다 읽기 트랜잭션 하나) 읽어 DTO 로 바꾼 뒤 바로 쓴다.
     *
     * @return 쓴 건수
     */
    private <E> long writeSlices(JsonGenerator gen, String name, Function<Pageable, Slice<E>> query,
                                 Function<List<E>, List<?>> toRows) {
        gen.writeName(name);
        gen.writeStartArray();
        long count = 0;
        Pageable page = PageRequest.of(0, PAGE_SIZE);
        while (page != null) {
            Pageable current = page;
            SliceRows rows = transactions.read(() -> {
                Slice<E> slice = query.apply(current);
                return new SliceRows(toRows.apply(slice.getContent()), slice.hasNext() ? slice.nextPageable() : null);
            });
            for (Object row : rows.rows()) {
                valueWriter.writeValue(gen, row);
            }
            count += rows.rows().size();
            page = rows.next();
        }
        gen.writeEndArray();
        return count;
    }

    // ========== 처음 읽는 작은 부분 (회원·동의·알림 설정·스케줄·그룹) ==========

    private Head readHead(Long memberId, LocalDateTime now) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        List<MedicationSchedule> schedules = scheduleRepository.findAllWithTimesByMemberId(memberId);
        Map<Long, String> scheduleNames = new LinkedHashMap<>();
        schedules.forEach(s -> scheduleNames.putIfAbsent(s.getMedicationScheduleId(), s.getName()));
        Map<Long, Long> groupBySchedule = schedules.isEmpty() ? Map.of()
                : groupLinkRepository.findGroupsByScheduleIds(scheduleNames.keySet()).stream()
                        .collect(Collectors.toMap(ScheduleGroupProjection::scheduleId, ScheduleGroupProjection::groupId,
                                (a, b) -> a));
        return new Head(
                new ExportMeta(now, "JSON", FORMAT_VERSION),
                memberData(member),
                memberConsentRepository.findByMember_MemberId(memberId).map(ExportJsonWriter::consentData).orElse(null),
                notificationSettingsRepository.findByMember_MemberId(memberId).map(NotificationSettingsResponse::from)
                        .orElse(null),
                schedules.stream().map(s -> scheduleData(s, groupBySchedule.get(s.getMedicationScheduleId()))).toList(),
                groupData(memberId, groupBySchedule),
                scheduleNames);
    }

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
        Collections.reverse(groups);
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

    private List<CustomSideEffectExportData> customSideEffects(Long memberId) {
        return sideEffectRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId).stream()
                .sorted(Comparator.comparing(SideEffect::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(s -> new CustomSideEffectExportData(s.getSideEffectId(), s.getName(), s.getCreatedAt()))
                .toList();
    }

    // ========== 조각 단위로 읽는 큰 목록 (트랜잭션 안에서 DTO 로) ==========

    private List<MedicationRecordExportData> recordRows(
            List<MedicationRecord> slice, Map<Long, String> scheduleNames, LocalDateTime now) {
        List<MedicationRecordExportData> rows = new ArrayList<>(slice.size());
        for (MedicationRecord r : slice) {
            Long scheduleId = r.getMedicationSchedule().getMedicationScheduleId();
            MedicationTime time = r.getMedicationTime();
            LocalDateTime plannedAt = r.getScheduledDate() != null
                    ? DosePolicy.plannedAt(r.getScheduledDate(), time.getTakeTime()) : null;
            String status = plannedAt != null ? dosePolicy.resolveStatus(plannedAt, r, now).name() : null;
            rows.add(new MedicationRecordExportData(
                    r.getMedicationRecordId(),
                    scheduleId,
                    scheduleNames.get(scheduleId),
                    time.getMedicationTimeId(),
                    r.getScheduledDate(),
                    plannedAt,
                    status,
                    r.getIsTakeMedication(),
                    r.getRealTakeTime()));
        }
        return rows;
    }

    private static List<MoodDiaryExportData> diaryRows(List<MoodDiary> slice) {
        List<MoodDiaryExportData> rows = new ArrayList<>(slice.size());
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
        return rows;
    }

    private List<SideEffectRecordExportData> sideEffectRows(List<SideEffectRecord> slice) {
        List<Long> ids = slice.stream().map(SideEffectRecord::getSideEffectRecordId).toList();
        Map<Long, List<SideEffectSideEffectRecord>> itemsByRecord = ids.isEmpty() ? Map.of()
                : sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(ids).stream()
                        .collect(Collectors.groupingBy(item -> item.getSideEffectRecord().getSideEffectRecordId()));
        List<SideEffectRecordExportData> rows = new ArrayList<>(slice.size());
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
        return rows;
    }

    private static List<SleepRecordExportData> sleepRows(List<SleepRecord> slice) {
        List<SleepRecordExportData> rows = new ArrayList<>(slice.size());
        for (SleepRecord s : slice) {
            rows.add(new SleepRecordExportData(s.getSleepRecordId(), s.getRecordDate(), s.getSleepAt(), s.getWakeAt(),
                    s.getDurationMinutes(), s.getRefreshed()));
        }
        return rows;
    }

    private static String nullSafe(String str) {
        return str != null ? str : "";
    }

    /** 처음 쓰는 작은 부분 ({@link #prepare} 결과, 스케줄 이름은 복약 기록의 medicationName 용) */
    public record Head(
            ExportMeta meta,
            MemberExportData member,
            ConsentExportData consent,
            NotificationSettingsResponse notificationSettings,
            List<MedicationScheduleExportData> schedules,
            List<MedicationGroupExportData> groups,
            Map<Long, String> scheduleNames
    ) {
    }

    /** 조각 하나의 DTO 와 다음 조각 (없으면 null) */
    private record SliceRows(List<?> rows, Pageable next) {
    }
}
