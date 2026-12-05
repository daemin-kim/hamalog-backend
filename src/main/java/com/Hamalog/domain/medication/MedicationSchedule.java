package com.Hamalog.domain.medication;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.domain.member.Member;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicationSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "medication_schedule_id")
    private Long medicationScheduleId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    /**
     * 복약 알림 시간 목록 (애그리게이트 내부 엔티티)
     * MedicationSchedule이 애그리게이트 루트로서 MedicationTime의 생명주기를 관리
     */
    @OneToMany(mappedBy = "medicationSchedule", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("takeTime ASC")
    private List<MedicationTime> medicationTimes = new ArrayList<>();

    // 보이는 글자 20자 (최악 UTF-16 160단위, V22)
    @Column(length = 160, nullable = false)
    private String name;

    @Column(name = "hospital_name", length = 160)
    private String hospitalName;

    @Column(name = "prescription_date")
    private LocalDate prescriptionDate;

    @Column(columnDefinition = "TEXT")
    private String memo;

    @Column(name = "start_of_ad", nullable = false)
    private LocalDate startOfAd;

    @Column(name = "prescription_days", nullable = false)
    private Integer prescriptionDays;

    @Column(name = "per_day", nullable = false)
    private Integer perDay;

    @Enumerated(EnumType.STRING)
    @Column(name = "alarm_type", nullable = false)
    private AlarmType alarmType;

    @Column(name = "image_path", length = 500)
    private String imagePath;

    @Column(name = "is_active")
    private Boolean isActive = true;

    /**
     * 복용을 끝낸 시각. 이 시각 전에 예정됐던 회차와 기록은 통계에 그대로 남는다.
     * 컬럼이 초 단위(DATETIME)라 초 아래는 버리고 넣는다 - 응답과 다시 읽은 값이 같게 ({@link #finish}).
     */
    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(name = "version")
    private Long version;

    public MedicationSchedule(
            Member member,
            String name,
            String hospitalName,
            LocalDate prescriptionDate,
            String memo,
            LocalDate startOfAd,
            Integer prescriptionDays,
            Integer perDay,
            AlarmType alarmType
    ) {
        this.member = member;
        this.name = name;
        this.hospitalName = hospitalName;
        this.prescriptionDate = prescriptionDate;
        this.memo = memo;
        this.startOfAd = startOfAd;
        this.prescriptionDays = prescriptionDays;
        this.perDay = perDay;
        this.alarmType = alarmType;
    }

    // ========== 도메인 로직 (비즈니스 규칙) ==========

    /**
     * 복약 스케줄 종료일 계산
     * @return 복약 종료 예정일
     */
    public LocalDate getEndDate() {
        return this.startOfAd.plusDays(this.prescriptionDays - 1);
    }

    /**
     * 복약 스케줄 만료 여부 확인
     * @return 오늘 기준 복약 기간이 종료되었으면 true
     */
    public boolean isExpired() {
        return AppClock.today().isAfter(getEndDate());
    }

    /**
     * 복약 스케줄 만료 여부 확인 (특정 날짜 기준)
     * @param referenceDate 기준 날짜
     * @return 기준 날짜 기준 복약 기간이 종료되었으면 true
     */
    public boolean isExpiredAt(LocalDate referenceDate) {
        return referenceDate.isAfter(getEndDate());
    }

    /**
     * 날짜가 복약 기간 [startOfAd, 종료일] 안인지 확인
     * @param date 논리적 날짜
     * @return 기간 안이면 true
     */
    public boolean isWithinPeriod(LocalDate date) {
        return !date.isBefore(this.startOfAd) && !date.isAfter(getEndDate());
    }

    /**
     * 이 스케줄에 (복용 시각, 논리적 날짜) 회차가 있는지 - 회차 조회·기록 검증·전체 회차 수·누적 복용 횟수가 모두 이 규칙을 쓴다.
     *
     * <p>회차 대상(복용 중이거나 끝낸 시각을 앎) && 복약 기간 [startOfAd, 종료일] 안 && 시각 적용일(effectiveFrom) 이후 &&
     * 예정 일시가 시각 삭제·복용 끝내기 전. 시각은 이 스케줄 소속이어야 한다 (호출하는 쪽이 확인).
     */
    public boolean hasDose(MedicationTime time, LocalDate logicalDate) {
        return hasDose(time, logicalDate, false);
    }

    /**
     * {@link #hasDose(MedicationTime, LocalDate)} + 기록 여부.
     *
     * <p>복용을 끝낸 시각 뒤에 예정됐던 회차라도 <b>끝내기 전에 기록했으면</b> 남긴다 (예: 저녁 약을 미리 먹고 복용 끝내기 -
     * 예전에는 그 기록이 오늘 회차·요약·캘린더·리포트·내보내기에서 사라졌다, QA R4-001). 기록 없는 회차는 그대로 없다.
     * 끝낸 뒤 새 기록은 끝낸 날에만 받는다 ({@link #acceptsRecord}) - 그 기록도 이 예외로 보인다.
     *
     * @param recorded 이 회차(시각·날짜)에 복약 기록이 있는지
     */
    public boolean hasDose(MedicationTime time, LocalDate logicalDate, boolean recorded) {
        if (!isDoseTarget() || !isWithinPeriod(logicalDate) || !time.isEffectiveOn(logicalDate)) {
            return false;
        }
        LocalDateTime plannedAt = DosePolicy.plannedAt(logicalDate, time.getTakeTime());
        if (time.isDeletedAt(plannedAt)) {
            // 지운(다시 복용 때 끝낸) 시각이라도 그 논리일의, 지운 뒤 예정이던 회차는 기록이 있을 때만 남긴다 - 기록 보존.
            // 기록을 취소하면 회차도 사라진다 (놓침으로 되살아나지 않게, 리뷰: 다시 복용 뒤 끝낸 날 기록 취소 → MISSED)
            return recorded && DosePolicy.logicalDateOf(time.getDeletedAt()).equals(logicalDate);
        }
        return !isFinishedAt(plannedAt) || recorded;
    }

    /**
     * 이 회차를 기록(새로 기록·수정·취소)할 수 있는지 - 회차 규칙 {@link #hasDose(MedicationTime, LocalDate, boolean)} 에
     * 오늘 안의 [되돌리기] 예외 두 가지를 더한다. 회차 API(단건·일괄, MedicationDoseCommandService)와 예전 기록 API
     * (MedicationRecordService)가 모두 이 규칙을 쓴다. 기록 가능 기간(오늘 포함 7일)·시각 소속은 호출하는 쪽이 따로 본다.
     *
     * <ul>
     *   <li>이미 기록이 있는 회차(수정·취소): 회차 규칙 그대로 - 지운 시각·끝낸 뒤 회차라도 그 기록은 보이므로 고칠 수 있다.</li>
     *   <li>새 기록: 회차가 있어야 한다. 예외는 <b>오늘(04:00 기준 논리적 날짜) 회차</b>에만 - 기록을 취소한 바로 그날 [되돌리기]
     *       (같은 PUT)로 다시 기록할 수 있게:
     *     <ul>
     *       <li><b>복용을 끝낸 날</b>(R4-008): 오늘 끝냈으면 끝낸 뒤 예정이던 오늘 회차.</li>
     *       <li><b>지우거나 바꾼 시각</b>(UX D50): 오늘 끝냈고({@code deleted_at} 이 오늘), 끝낼 때 오늘 회차에 기록이 있었고
     *           ({@link MedicationTime#isEndedWithRecord()}), 같은 복용 시각을 다시 넣은 시각이 오늘 회차를 갖지 않을 때
     *           ({@link #replacesToday}). 예: 기록한 08:00 을 지움 → 기록 취소(회차 사라짐) → [되돌리기] = 200,
     *           기록한 08:00 을 09:00 으로 바꿈(09:00 은 내일부터) → 08:00 취소 → [되돌리기] = 200.</li>
     *     </ul>
     *   </li>
     * </ul>
     * 예전에는 오늘 끝난 시각이면 기록 여부와 상관없이 오늘 하루 종일 받고 날짜도 보지 않아, 같은 날 회차가 둘이 됐다 (리뷰 M1·L3):
     * 기록 없던 08:00 을 지우고 08:00 을 다시 넣은 뒤 옛 08:00 기록, 08:00 기록 → 취소 → 09:00 으로 바꾼 뒤 옛 08:00 기록,
     * 기록한 08:00 지움 → 취소 → 08:00 다시 넣음 → 옛 08:00 [되돌리기], 그리고 이틀 전에 지운 시각이 오늘 복용을 끝내면 그날 회차로
     * 기록됐다. 이제 모두 받지 않는다 (지운 시각이면 호출하는 쪽이 404 TIME_NOT_FOUND - 앱은 '목록이 바뀌었어요' 로 다시 읽는다).
     *
     * @param recorded 이 회차에 지금 기록이 있는지
     * @param today    오늘 (04:00 기준 논리적 날짜)
     */
    public boolean acceptsRecord(MedicationTime time, LocalDate logicalDate, boolean recorded, LocalDate today) {
        if (recorded || hasDose(time, logicalDate, false)) {
            return hasDose(time, logicalDate, recorded);
        }
        if (!logicalDate.equals(today)) {
            return false;
        }
        if (time.isDeletedAt(DosePolicy.plannedAt(logicalDate, time.getTakeTime()))) {
            return undoableAfterEnding(time, today) && hasDose(time, logicalDate, true);
        }
        return isFinishedOn(today) && hasDose(time, logicalDate, true);
    }

    /** 오늘 복용을 끝냈는지 (04:00 기준 논리적 날짜) */
    private boolean isFinishedOn(LocalDate today) {
        return !Boolean.TRUE.equals(this.isActive) && this.finishedAt != null
                && DosePolicy.logicalDateOf(this.finishedAt).equals(today);
    }

    /** 오늘 지우거나 바꾼 시각의 오늘 회차를 [되돌리기]로 다시 기록할 수 있는지 (UX D50, {@link #acceptsRecord}) */
    private boolean undoableAfterEnding(MedicationTime ended, LocalDate today) {
        return ended.isEndedWithRecord() && !ended.isErased()
                && DosePolicy.logicalDateOf(ended.getDeletedAt()).equals(today)
                && this.medicationTimes.stream().noneMatch(other -> replacesToday(other, ended, today));
    }

    /**
     * {@code other} 가 끝낸 시각과 같은 복용 시각으로 다시 넣은 시각이라 오늘 그 회차를 맡는지 - 그러면 옛 시각의 [되돌리기]는 받지 않는다
     * (같은 날 같은 시각 회차가 둘이 되지 않게).
     * <ul>
     *   <li>복용 중이고 오늘부터 적용되는 같은 시각 (기록한 08:00 을 지우고 다시 넣은 08:00 은 내일부터라 해당 없음 - [되돌리기] 가능)</li>
     *   <li>그 뒤에 다시 넣었다가 오늘 또 지운 같은 시각으로, 끝낼 때 기록이 있던 것 (그쪽 회차가 오늘 남거나 그쪽이 [되돌리기]를 받는다 -
     *       나중에 생긴 쪽 하나만)</li>
     * </ul>
     */
    private static boolean replacesToday(MedicationTime other, MedicationTime ended, LocalDate today) {
        if (other == ended || other.isErased() || !other.getTakeTime().equals(ended.getTakeTime())
                || !other.isEffectiveOn(today)) {
            return false;
        }
        if (!other.isDeleted()) {
            return true;
        }
        return other.isEndedWithRecord() && DosePolicy.logicalDateOf(other.getDeletedAt()).equals(today)
                && createdAfter(other, ended);
    }

    /** a 가 b 보다 나중에 생긴 시각인지 (ID 순, 저장 전이면 생긴 시각) */
    private static boolean createdAfter(MedicationTime a, MedicationTime b) {
        if (a.getMedicationTimeId() != null && b.getMedicationTimeId() != null) {
            return a.getMedicationTimeId() > b.getMedicationTimeId();
        }
        return a.getCreatedAt() != null && (b.getCreatedAt() == null || a.getCreatedAt().isAfter(b.getCreatedAt()));
    }

    /**
     * 그 복용 시각의 회차가 '등록된' 시각 = 스케줄 등록 시각과 복용 시각이 생긴 시각 중 늦은 쪽 (모르면 null, D44)
     */
    public LocalDateTime registeredAt(MedicationTime time) {
        LocalDateTime timeCreatedAt = time.getCreatedAt();
        if (this.createdAt == null) {
            return timeCreatedAt;
        }
        return timeCreatedAt != null && timeCreatedAt.isAfter(this.createdAt) ? timeCreatedAt : this.createdAt;
    }

    /**
     * 등록하기 전에 예정됐던 회차인지 (D44 - 기록이 없으면 BEFORE_REGISTRATION, 전체 회차·이행률에서 빠짐)
     */
    public boolean isBeforeRegistration(MedicationTime time, LocalDate logicalDate) {
        LocalDateTime registeredAt = registeredAt(time);
        return registeredAt != null && DosePolicy.plannedAt(logicalDate, time.getTakeTime()).isBefore(registeredAt);
    }

    /**
     * 처방 전체 회차 수 (홈 '(n/전체)', 기록을 모를 때). 기록을 반영한 값은 {@link ScheduleDoseProgress}.
     */
    public int getTotalDoseCount() {
        return ScheduleDoseProgress.of(this, List.of()).totalCount();
    }

    /**
     * 몇 번째 회차인지 (기록을 모를 때). 기록을 반영한 값은 {@link ScheduleDoseProgress#indexOf}.
     */
    public int doseIndexOf(LocalDate logicalDate, MedicationTime time) {
        return ScheduleDoseProgress.of(this, List.of()).indexOf(logicalDate, time);
    }

    /**
     * 등록 시각을 남긴다 (서비스가 주입된 Clock 으로 부른다, 이미 있으면 그대로). 없으면 저장할 때 현재 시각.
     */
    public void registerAt(LocalDateTime registeredAt) {
        if (this.createdAt == null) {
            this.createdAt = registeredAt;
        }
    }

    /**
     * 남은 복약 일수 계산
     * @return 남은 일수 (만료 시 0 반환)
     */
    public int getRemainingDays() {
        long remaining = ChronoUnit.DAYS.between(AppClock.today(), getEndDate()) + 1;
        return Math.max(0, (int) remaining);
    }

    /**
     * 복약 진행률 계산 (백분율)
     * @return 0~100 사이의 진행률
     */
    public int getProgressPercentage() {
        long totalDays = this.prescriptionDays;
        long elapsedDays = ChronoUnit.DAYS.between(this.startOfAd, AppClock.today()) + 1;

        if (elapsedDays <= 0) return 0;
        if (elapsedDays >= totalDays) return 100;

        return (int) ((elapsedDays * 100) / totalDays);
    }

    /**
     * 복약이 시작되었는지 확인
     * @return 오늘이 복약 시작일 이후면 true
     */
    public boolean hasStarted() {
        return !AppClock.today().isBefore(this.startOfAd);
    }

    /**
     * 현재 복약 중인지 확인 (시작됨 & 만료되지 않음 & 활성 상태)
     * @return 현재 복약 중이면 true
     */
    public boolean isOngoing() {
        return hasStarted() && !isExpired() && Boolean.TRUE.equals(this.isActive);
    }

    /**
     * 총 복용 횟수 계산
     * @return 처방 기간 동안의 총 복용 횟수
     */
    public int getTotalDosageCount() {
        return this.prescriptionDays * this.perDay;
    }

    /**
     * 알람 활성화 여부 확인
     * @return 알람 타입이 설정되어 있으면 true
     */
    public boolean isAlarmEnabled() {
        return this.alarmType != null;
    }

    // ========== 상태 변경 메서드 ==========

    public void update(
            String name,
            String hospitalName,
            LocalDate prescriptionDate,
            String memo,
            LocalDate startOfAd,
            Integer prescriptionDays,
            Integer perDay,
            AlarmType alarmType
    ) {
        this.name = name;
        this.hospitalName = hospitalName;
        this.prescriptionDate = prescriptionDate;
        this.memo = memo;
        this.startOfAd = startOfAd;
        this.prescriptionDays = prescriptionDays;
        this.perDay = perDay;
        this.alarmType = alarmType;
    }

    public void updateImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public void removeImage() {
        this.imagePath = null;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = AppClock.now();
        }
    }

    /**
     * 복용 중으로 되돌린다 (끝낸 시각을 지움). 끝낸 기간의 회차가 다시 생기므로 날이 바뀐 뒤 다시 복용은 {@link #resume} 을 쓴다.
     */
    public void activate() {
        this.isActive = true;
        this.finishedAt = null;
    }

    /**
     * 다시 복용 (PATCH active=true). 쉰 기간(끝낸 시각 ~ 다시 복용한 날 전)에는 회차가 없다.
     *
     * <p>예전에는 끝낸 시각만 지워 쉰 기간 전체가 기록 없는 '놓침'으로 되살아났다 (통계·리포트·캘린더·내보내기).
     * <ul>
     *   <li>끝낸 날(04:00 기준 논리적 날짜)에 다시 복용하면 시각을 그대로 두고 끝낸 시각만 지운다 (그날 회차가 그대로 돌아온다)</li>
     *   <li>다음 날 이후면 시각마다: 끝낸 시각에서 끝내고(끝내기 전에 미리 기록한 끝낸 날 회차는 R4-001 처럼 남긴다),
     *       같은 시각을 다시 복용한 날부터 새로 만든다 - 시각 수정과 같은 방식이라 지난 회차·기록·순번(D22)은 그대로고,
     *       새 시각의 오늘 회차 중 다시 복용하기 전 시각은 등록 전 회차(D44, 기록 가능·놓침 아님)다.
     *       쉬는 동안 지운 시각도 끝낸 시각까지로 줄인다 (그 사이 회차가 되살아나지 않게)</li>
     *   <li>쉬는 동안 오늘부터로 새로 넣은 시각도 같은 방식으로 바꾼다 - 오늘 다시 복용하기 전 회차가 놓침이 되지 않게
     *       (새 시각의 생긴 시각 = 다시 복용한 시각). 내일 이후부터 적용되는 시각은 그대로 둔다</li>
     * </ul>
     *
     * @param now 다시 복용한 시각
     * @return 새로 만든 시각들 (끝낸 날 다시 복용했거나 바꿀 시각이 없으면 빈 목록)
     */
    public List<MedicationTime> resume(LocalDateTime now) {
        LocalDateTime finished = this.finishedAt;
        activate();
        if (finished == null) {
            return List.of(); // 복용 중이었거나, 끝낸 시각을 모르는 예전 데이터
        }
        LocalDate finishDay = DosePolicy.logicalDateOf(finished);
        LocalDate today = DosePolicy.logicalDateOf(now);
        if (!today.isAfter(finishDay)) {
            return List.of();
        }
        List<MedicationTime> resumed = new ArrayList<>();
        for (MedicationTime time : List.copyOf(this.medicationTimes)) {
            boolean live = !time.isDeleted();
            boolean startsAfterToday = time.getEffectiveFrom() != null && time.getEffectiveFrom().isAfter(today);
            if ((live && startsAfterToday) || (!live && !time.getDeletedAt().isAfter(finished))) {
                continue;
            }
            // 끝낸 시각에서 끝낸다. 끝낸 날의 끝낸 뒤 예정 회차는 hasDose 가 '기록이 있을 때만' 남긴다
            time.endNoLaterThan(finished);
            if (live) {
                MedicationTime copy = new MedicationTime(this, time.getTakeTime(), today, now);
                this.medicationTimes.add(copy);
                resumed.add(copy);
            }
        }
        return resumed;
    }

    public void deactivate() {
        finish(AppClock.now());
    }

    /**
     * 복용 끝내기. 삭제와 달리 끝낸 시각 전의 회차·기록·통계는 보존된다.
     */
    public void finish(LocalDateTime at) {
        this.isActive = false;
        if (this.finishedAt == null) {
            this.finishedAt = at.truncatedTo(ChronoUnit.SECONDS);
        }
    }

    /** 회차 계산 대상인지 (복용 중이거나, 언제 끝냈는지 아는 스케줄) */
    public boolean isDoseTarget() {
        return Boolean.TRUE.equals(this.isActive) || this.finishedAt != null;
    }

    /** 해당 일시에 이미 복용을 끝낸 상태인지 */
    public boolean isFinishedAt(LocalDateTime dateTime) {
        return !Boolean.TRUE.equals(this.isActive) && this.finishedAt != null && !dateTime.isBefore(this.finishedAt);
    }

    public void setActive(boolean isActive) {
        this.isActive = isActive;
    }

    public boolean hasImage() {
        return this.imagePath != null && !this.imagePath.isBlank();
    }

    // ========== MedicationTime 관리 메서드 (애그리게이트 루트를 통한 접근) ==========

    /**
     * 복약 알림 시간 추가
     * 애그리게이트 루트를 통해서만 MedicationTime을 추가할 수 있음
     * @param takeTime 복용 시간
     * @return 생성된 MedicationTime
     */
    public MedicationTime addMedicationTime(LocalTime takeTime) {
        MedicationTime medicationTime = new MedicationTime(this, takeTime);
        this.medicationTimes.add(medicationTime);
        return medicationTime;
    }

    /**
     * 복약 알림 시간 제거
     * @param medicationTime 제거할 MedicationTime
     */
    public void removeMedicationTime(MedicationTime medicationTime) {
        this.medicationTimes.remove(medicationTime);
    }

    /**
     * 특정 ID의 복약 알림 시간 제거
     * @param medicationTimeId 제거할 MedicationTime의 ID
     * @return 제거 성공 여부
     */
    public boolean removeMedicationTimeById(Long medicationTimeId) {
        return this.medicationTimes.removeIf(
                mt -> mt.getMedicationTimeId() != null && mt.getMedicationTimeId().equals(medicationTimeId)
        );
    }

    /**
     * 모든 복약 알림 시간 제거
     */
    public void clearMedicationTimes() {
        this.medicationTimes.clear();
    }

    /**
     * 복약 알림 시간 목록 조회 (불변 리스트 반환)
     * @return 복약 알림 시간 불변 리스트
     */
    public List<MedicationTime> getMedicationTimesReadOnly() {
        return Collections.unmodifiableList(this.medicationTimes);
    }

    /**
     * 특정 ID의 복약 알림 시간 조회
     * @param medicationTimeId 조회할 MedicationTime의 ID
     * @return MedicationTime (없으면 null)
     */
    public MedicationTime findMedicationTimeById(Long medicationTimeId) {
        return this.medicationTimes.stream()
                .filter(mt -> mt.getMedicationTimeId() != null && mt.getMedicationTimeId().equals(medicationTimeId))
                .findFirst()
                .orElse(null);
    }

    /**
     * 복약 알림 시간 개수 조회
     * @return 알림 시간 개수
     */
    public int getMedicationTimeCount() {
        return this.medicationTimes.size();
    }
}
