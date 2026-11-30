package com.Hamalog.domain.medication;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 스케줄 하나의 진행 (홈 '(n/전체)'·누적 복용 횟수) - 회차 규칙({@link MedicationSchedule#hasDose})과 기록으로 계산한다.
 *
 * <ul>
 *   <li>totalCount = 복약 기간에 있는 회차 수, doseIndex = 그 회차들의 예정 일시 순번 (같은 시각은 복용 시각 ID 순)</li>
 *   <li>takenCount = 그 회차에 붙은 복용 기록 수 → 항상 takenCount ≤ totalCount</li>
 * </ul>
 * 표기 '(n/전체)' 는 기록 여부와 무관하다 (UX D22). 등록 전 회차(D44)도 과정의 회차라 순번·전체에 들어가고,
 * 기록하지 않은 등록 전 회차가 빠지는 곳은 복용률 분모·놓침·미션뿐이다 ({@link DoseTally}).
 * (QA-025·026: 예전에는 여기서도 빼서 순번이 다음 회차와 겹치고, 체크하면 '4번 중' → '5번 중' 으로 바뀌었다)
 *
 * <p>회차는 만들 때 한 번만 펼쳐 예정 일시 순으로 정렬해 둔다 - 시각 행마다 실제로 쓰인 날짜 범위(적용일 ~ 지운 날·끝낸 날)만 본다.
 * 예전에는 회차 하나의 순번마다 '모든 시각 행 × 처방 기간 전체'를 다시 훑어, 시각을 자주 바꿔 지운 행이 쌓이면 느려졌다 (리뷰).
 */
public final class ScheduleDoseProgress {

    /**
     * 기록된 회차 (복용 여부 포함)
     */
    public record RecordedDose(Long timeId, LocalDate date, boolean taken) {
    }

    private record DoseRef(Long timeId, LocalDate date) {
    }

    /** 회차 하나 - 정렬 기준: 예정 일시, 같으면 복용 시각 ID (ID 없는 것은 뒤) */
    private record Slot(LocalDateTime plannedAt, Long timeId) {
    }

    private static final Comparator<Slot> ORDER = Comparator.comparing(Slot::plannedAt)
            .thenComparing(Slot::timeId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final MedicationSchedule schedule;
    /** 기록이 있는 회차 - 복용을 끝낸 뒤 예정이던 회차도 기록이 있으면 센다 (R4-001) */
    private final Set<DoseRef> recorded;
    private final long takenCount;
    /** 이 스케줄의 모든 회차 (예정 일시 순) */
    private final List<Slot> slots;

    private ScheduleDoseProgress(MedicationSchedule schedule, Set<DoseRef> recorded, long takenCount) {
        this.schedule = schedule;
        this.recorded = recorded;
        this.takenCount = takenCount;
        this.slots = expand();
    }

    private List<Slot> expand() {
        if (!schedule.isDoseTarget()) {
            return List.of();
        }
        Map<Long, LocalDate> lastRecorded = new HashMap<>();
        for (DoseRef ref : recorded) {
            lastRecorded.merge(ref.timeId(), ref.date(), (a, b) -> a.isAfter(b) ? a : b);
        }
        List<Slot> result = new ArrayList<>();
        for (MedicationTime time : schedule.getMedicationTimes()) {
            LocalDate from = schedule.getStartOfAd();
            if (time.getEffectiveFrom() != null && time.getEffectiveFrom().isAfter(from)) {
                from = time.getEffectiveFrom();
            }
            LocalDate to = lastDoseDay(time, lastRecorded.get(time.getMedicationTimeId()));
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                if (counts(time, date)) {
                    result.add(new Slot(DosePolicy.plannedAt(date, time.getTakeTime()), time.getMedicationTimeId()));
                }
            }
        }
        result.sort(ORDER);
        return result;
    }

    /**
     * 이 시각에 회차가 있을 수 있는 마지막 날 - 그 뒤 날짜는 {@link MedicationSchedule#hasDose} 가 언제나 false 다.
     * 지운 시각은 지운 날까지 (그날 지운 뒤 회차는 기록이 있을 때만), 끝낸 스케줄은 끝낸 날과 마지막 기록한 날 중 늦은 날까지.
     */
    private LocalDate lastDoseDay(MedicationTime time, LocalDate lastRecordedDate) {
        LocalDate to = schedule.getEndDate();
        if (time.getDeletedAt() != null) {
            to = earlier(to, DosePolicy.logicalDateOf(time.getDeletedAt()));
        }
        if (schedule.getFinishedAt() != null && !Boolean.TRUE.equals(schedule.getIsActive())) {
            LocalDate finishDay = DosePolicy.logicalDateOf(schedule.getFinishedAt());
            LocalDate last = lastRecordedDate != null && lastRecordedDate.isAfter(finishDay) ? lastRecordedDate : finishDay;
            to = earlier(to, last);
        }
        return to;
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    /**
     * @param records 이 스케줄의 기록 (회차 날짜가 있는 것)
     */
    public static ScheduleDoseProgress of(MedicationSchedule schedule, Collection<RecordedDose> records) {
        long taken = 0;
        Set<DoseRef> recorded = new HashSet<>();
        for (RecordedDose record : records) {
            MedicationTime time = schedule.findMedicationTimeById(record.timeId());
            if (time == null || record.date() == null || !schedule.hasDose(time, record.date(), true)) {
                continue; // 회차가 없는 기록(기간 밖·시각 삭제 뒤 등)은 세지 않는다
            }
            recorded.add(new DoseRef(record.timeId(), record.date()));
            if (record.taken()) {
                taken++;
            }
        }
        return new ScheduleDoseProgress(schedule, recorded, taken);
    }

    public long takenCount() {
        return takenCount;
    }

    public int totalCount() {
        return slots.size();
    }

    /**
     * 몇 번째 회차인지 (1부터) = 예정 일시가 더 이른 회차 수 + 1 (같은 예정 일시는 복용 시각 ID 순)
     */
    public int indexOf(LocalDate logicalDate, MedicationTime time) {
        Slot target = new Slot(DosePolicy.plannedAt(logicalDate, time.getTakeTime()), time.getMedicationTimeId());
        int pos = Collections.binarySearch(slots, target, ORDER);
        int before = pos >= 0 ? firstEqual(pos, target) : -pos - 1;
        return before + 1;
    }

    /** 같은 키가 여럿이면(ID 없는 시각) 그 첫 위치 */
    private int firstEqual(int pos, Slot target) {
        while (pos > 0 && ORDER.compare(slots.get(pos - 1), target) == 0) {
            pos--;
        }
        return pos;
    }

    private boolean counts(MedicationTime time, LocalDate date) {
        return schedule.hasDose(time, date, recorded.contains(new DoseRef(time.getMedicationTimeId(), date)));
    }
}
