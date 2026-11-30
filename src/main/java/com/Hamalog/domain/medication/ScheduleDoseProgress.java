package com.Hamalog.domain.medication;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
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
 */
public final class ScheduleDoseProgress {

    /**
     * 기록된 회차 (복용 여부 포함)
     */
    public record RecordedDose(Long timeId, LocalDate date, boolean taken) {
    }

    private record DoseRef(Long timeId, LocalDate date) {
    }

    private final MedicationSchedule schedule;
    /** 기록이 있는 회차 - 복용을 끝낸 뒤 예정이던 회차도 기록이 있으면 센다 (R4-001) */
    private final Set<DoseRef> recorded;
    private final long takenCount;
    private final int totalCount;

    private ScheduleDoseProgress(MedicationSchedule schedule, Set<DoseRef> recorded, long takenCount) {
        this.schedule = schedule;
        this.recorded = recorded;
        this.takenCount = takenCount;
        int total = 0;
        for (MedicationTime time : schedule.getMedicationTimes()) {
            for (LocalDate date = schedule.getStartOfAd(); !date.isAfter(schedule.getEndDate()); date = date.plusDays(1)) {
                if (counts(time, date)) {
                    total++;
                }
            }
        }
        this.totalCount = total;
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
        return totalCount;
    }

    /**
     * 몇 번째 회차인지 (1부터)
     */
    public int indexOf(LocalDate logicalDate, MedicationTime time) {
        LocalDateTime target = DosePolicy.plannedAt(logicalDate, time.getTakeTime());
        int before = 0;
        for (MedicationTime other : schedule.getMedicationTimes()) {
            for (LocalDate date = schedule.getStartOfAd(); !date.isAfter(schedule.getEndDate()); date = date.plusDays(1)) {
                LocalDateTime plannedAt = DosePolicy.plannedAt(date, other.getTakeTime());
                boolean earlier = plannedAt.isBefore(target)
                        || (plannedAt.equals(target) && other != time && isEarlierId(other, time));
                if (earlier && counts(other, date)) {
                    before++;
                }
            }
        }
        return before + 1;
    }

    private boolean counts(MedicationTime time, LocalDate date) {
        return schedule.hasDose(time, date, recorded.contains(new DoseRef(time.getMedicationTimeId(), date)));
    }

    private static boolean isEarlierId(MedicationTime a, MedicationTime b) {
        Long idA = a.getMedicationTimeId();
        Long idB = b.getMedicationTimeId();
        if (idA == null || idB == null) {
            return idB == null && idA != null;
        }
        return idA < idB;
    }
}
