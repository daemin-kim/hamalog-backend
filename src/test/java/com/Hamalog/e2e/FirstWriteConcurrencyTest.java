package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.diary.request.MoodDiaryCreateRequest;
import com.Hamalog.dto.sleep.request.SleepRecordCreateRequest;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.diary.DiaryAlreadyExistsException;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.service.diary.MoodDiaryService;
import com.Hamalog.service.notification.NotificationSettingsService;
import com.Hamalog.service.sideEffect.RecentSideEffectService;
import com.Hamalog.service.sleep.SleepRecordService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "없으면 만들기" 동시 요청 (실제 트랜잭션, 여러 스레드)
 *
 * 회귀: 앱이 여러 화면에서 처음 알림 설정을 동시에 조회하거나, 같은 증상을 두 번 숨기면 둘 다 "없음" 을 보고 만들다
 * 한쪽이 유니크 위반 → 409 RESOURCE_CONFLICT 였다. 같은 날짜 일기 동시 생성은 일반 409 대신 DIARY_ALREADY_EXISTS 여야 한다.
 */
@DisplayName("동시성: 처음 만드는 행 (알림 설정·최근 증상 숨김·마음 일기·복약 그룹)")
class FirstWriteConcurrencyTest extends BaseE2ETest {

    private static final int THREADS = 8;

    @Autowired
    private NotificationSettingsService notificationSettingsService;

    @Autowired
    private RecentSideEffectService recentSideEffectService;

    @Autowired
    private MoodDiaryService moodDiaryService;

    @Autowired
    private SleepRecordService sleepRecordService;

    @Autowired
    private SideEffectRepository sideEffectRepository;

    @Autowired
    private com.Hamalog.service.sideEffect.SideEffectCatalogService sideEffectCatalogService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("처음 알림 설정 조회가 동시에 와도 모두 성공하고 설정 행은 1개")
    void concurrentFirstNotificationSettingsRead() throws Exception {
        Long memberId = testMember.getMemberId();

        List<Object> outcomes = runConcurrently(() -> notificationSettingsService.getSettings(memberId));

        assertThat(outcomes).noneMatch(Throwable.class::isInstance);
        assertThat(count("notification_settings", memberId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("처음 알림 설정 수정이 동시에 와도 409 없이 모두 반영된다")
    void concurrentFirstNotificationSettingsUpdate() throws Exception {
        Long memberId = testMember.getMemberId();
        var request = new com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest(
                null, null, null, true, null, null, null, null, null);

        List<Object> outcomes = runConcurrently(() -> notificationSettingsService.updateSettings(memberId, request));

        // 같은 행을 동시에 고치면 낙관적 락으로 일부가 실패할 수는 있지만, 처음 만들기 경합(유니크 위반)은 없어야 한다
        assertThat(outcomes).filteredOn(Throwable.class::isInstance)
                .allMatch(e -> e instanceof org.springframework.orm.ObjectOptimisticLockingFailureException);
        assertThat(count("notification_settings", memberId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 증상을 동시에 처음 숨겨도 모두 성공하고 숨김 행은 1개")
    void concurrentFirstHide() throws Exception {
        Long memberId = testMember.getMemberId();
        Long headacheId = sideEffectRepository.findByCodeIn(List.of(SystemSideEffect.HEADACHE.name())).get(0).getSideEffectId();

        List<Object> outcomes = runConcurrently(() -> {
            recentSideEffectService.hideFromRecent(memberId, headacheId);
            return "ok";
        });

        assertThat(outcomes).noneMatch(Throwable.class::isInstance);
        assertThat(count("side_effect_recent_hide", memberId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 날짜 일기를 동시에 만들면 1건만 생기고 나머지는 DIARY_ALREADY_EXISTS")
    void concurrentDiaryCreate() throws Exception {
        Long memberId = testMember.getMemberId();
        var request = new MoodDiaryCreateRequest(TestClockConfig.NOW.toLocalDate().minusDays(10),
                MoodType.HAPPY, DiaryType.MOOD_ONLY, null, null, null, null, null);

        List<Object> outcomes = runConcurrently(() -> moodDiaryService.createMoodDiary(memberId, request));

        assertThat(outcomes).filteredOn(o -> !(o instanceof Throwable)).hasSize(1);
        assertThat(outcomes).filteredOn(Throwable.class::isInstance)
                .hasSize(THREADS - 1)
                .allMatch(DiaryAlreadyExistsException.class::isInstance);
        assertThat(count("mood_diary", memberId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 이름 그룹을 동시에 만들면 1개만 생기고 나머지는 409 DUPLICATE_GROUP_NAME (V23 회원별 이름 유니크)")
    void concurrentGroupCreate() throws Exception {
        Long memberId = testMember.getMemberId();
        var request = new com.Hamalog.dto.medication.request.MedicationScheduleGroupCreateRequest("영양제", null, null);

        List<Object> outcomes = runConcurrently(() -> medicationScheduleGroupService.createGroup(memberId, request));

        assertThat(outcomes).filteredOn(o -> !(o instanceof Throwable)).hasSize(1);
        assertThat(outcomes).filteredOn(Throwable.class::isInstance)
                .hasSize(THREADS - 1)
                .allSatisfy(e -> assertThat(e).isInstanceOf(com.Hamalog.exception.CustomException.class)
                        .extracting("errorCode").isEqualTo(com.Hamalog.exception.ErrorCode.DUPLICATE_GROUP_NAME));
        assertThat(count("medication_schedule_group", memberId)).isEqualTo(1);
    }

    @Autowired
    private com.Hamalog.service.medication.MedicationScheduleGroupService medicationScheduleGroupService;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 날 수면 기록을 동시에 만들면 하나만 저장되고 나머지는 SLEEP_RECORD_ALREADY_EXISTS")
    void concurrentSleepRecordCreate() throws Exception {
        Long memberId = testMember.getMemberId();
        LocalDateTime wakeAt = TestClockConfig.NOW.toLocalDate().minusDays(3).atTime(7, 30);
        var request = new SleepRecordCreateRequest(wakeAt.minusHours(8), wakeAt, true);

        List<Object> outcomes = runConcurrently(() -> sleepRecordService.createSleepRecord(memberId, request));

        assertThat(outcomes).filteredOn(o -> !(o instanceof Throwable)).hasSize(1);
        assertThat(outcomes).filteredOn(Throwable.class::isInstance)
                .hasSize(THREADS - 1)
                .allSatisfy(t -> assertThat(t).isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SLEEP_RECORD_ALREADY_EXISTS)));
        assertThat(count("sleep_record", memberId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("같은 이름 직접 입력 증상을 동시에 만들어도 409 없이 모두 같은 증상을 받고(하나만 created) 행은 1개")
    void concurrentCustomSideEffectCreate() throws Exception {
        Long memberId = testMember.getMemberId();
        var request = new com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest("손 떨림 심함");

        List<Object> outcomes = runConcurrently(() -> sideEffectCatalogService.createCustomSideEffect(memberId, request));

        assertThat(outcomes).noneMatch(Throwable.class::isInstance);
        List<com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse> responses = outcomes.stream()
                .map(com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse.class::cast)
                .toList();
        assertThat(responses).extracting(com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse::sideEffectId)
                .containsOnly(responses.get(0).sideEffectId());
        assertThat(responses).filteredOn(com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse::created).hasSize(1);
        assertThat(count("side_effect", memberId)).isEqualTo(1);
    }

    private List<Object> runConcurrently(Callable<Object> task) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        Queue<Object> results = new ConcurrentLinkedQueue<>();
        for (int i = 0; i < THREADS; i++) {
            executor.submit(() -> {
                try {
                    start.await();
                    results.add(task.call());
                } catch (Throwable e) {
                    results.add(e);
                }
            });
        }
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        assertThat(results).hasSize(THREADS);
        return new ArrayList<>(results);
    }

    private int count(String table, Long memberId) {
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
        return rows == null ? 0 : rows;
    }
}
