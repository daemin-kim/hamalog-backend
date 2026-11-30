package com.Hamalog.service.sleep;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sleep.SleepEvaluation;
import com.Hamalog.domain.sleep.SleepRecord;
import com.Hamalog.dto.sleep.request.SleepRecordCreateRequest;
import com.Hamalog.dto.sleep.request.SleepRecordUpdateRequest;
import com.Hamalog.dto.sleep.response.SleepRecordResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("수면 기록 서비스 테스트")
class SleepRecordServiceTest {

    @Mock
    private SleepRecordRepository sleepRecordRepository;

    @Mock
    private MemberRepository memberRepository;

    /** 업무 시각 (오늘 = 2026-11-29) */
    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.fixed(
            LocalDateTime.of(2026, 11, 29, 12, 0).atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant(),
            java.time.ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private SleepRecordService sleepRecordService;

    private static final long MEMBER_ID = 1L;
    private static final LocalDateTime SLEEP_AT = LocalDateTime.of(2026, 11, 28, 23, 40);
    private static final LocalDateTime WAKE_AT = LocalDateTime.of(2026, 11, 29, 7, 30);
    private static final LocalDate RECORD_DATE = LocalDate.of(2026, 11, 29);

    private Member me;
    private Member other;

    @BeforeEach
    void setUp() {
        me = member(MEMBER_ID);
        other = member(2L);
    }

    private static Member member(long memberId) {
        Member member = Member.builder()
                .loginId("m" + memberId + "@hamalog.com").password("pw").name("회원").nickName("회원")
                .phoneNumber("01000000000").birth(LocalDate.of(1990, 1, 1)).createdAt(LocalDateTime.now())
                .build();
        ReflectionTestUtils.setField(member, "memberId", memberId);
        return member;
    }

    private static SleepRecord savedRecord(Member owner, long id, LocalDateTime sleepAt, LocalDateTime wakeAt) {
        SleepRecord record = new SleepRecord(owner, sleepAt, wakeAt, true);
        ReflectionTestUtils.setField(record, "sleepRecordId", id);
        return record;
    }

    private void givenSaveAssignsId(long id) {
        when(sleepRecordRepository.saveAndFlush(any(SleepRecord.class))).thenAnswer(invocation -> {
            SleepRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "sleepRecordId", id);
            return record;
        });
    }

    @Nested
    @DisplayName("생성")
    class Create {

        @Test
        @DisplayName("성공: 기상 날짜로 기록하고 수면 시간·평가를 응답한다")
        void success() {
            // given
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE)).thenReturn(false);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            givenSaveAssignsId(10L);

            // when
            SleepRecordResponse response = sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, WAKE_AT, true));

            // then
            assertThat(response.sleepRecordId()).isEqualTo(10L);
            assertThat(response.memberId()).isEqualTo(MEMBER_ID);
            assertThat(response.recordDate()).isEqualTo(RECORD_DATE);
            assertThat(response.durationMinutes()).isEqualTo(470);
            assertThat(response.evaluation()).isEqualTo(SleepEvaluation.GOOD);
            assertThat(response.refreshed()).isTrue();
        }

        @Test
        @DisplayName("실패: 같은 날짜 기록이 있으면 409")
        void fail_duplicateDate() {
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE)).thenReturn(true);

            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, WAKE_AT, null)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
            verify(sleepRecordRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("실패: 동시에 저장되어 유니크 제약에 걸려도 409")
        void fail_raceOnUniqueConstraint() {
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE)).thenReturn(false);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sleepRecordRepository.saveAndFlush(any(SleepRecord.class)))
                    .thenThrow(new DuplicateKeyException("uk_sleep_record_member_date"));

            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, WAKE_AT, null)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
        }

        @Test
        @DisplayName("실패: 유니크 위반이 아닌 무결성 위반(값이 김·FK)은 409 로 바꾸지 않고 그대로 던진다")
        void fail_otherIntegrityViolationIsNotConflict() {
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE)).thenReturn(false);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            DataIntegrityViolationException fkViolation = new DataIntegrityViolationException("fk_sleep_record_member");
            when(sleepRecordRepository.saveAndFlush(any(SleepRecord.class))).thenThrow(fkViolation);

            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, WAKE_AT, null)))
                    .isSameAs(fkViolation);
        }

        @Test
        @DisplayName("실패: 기상 ≤ 취침이면 400")
        void fail_invalidPeriod() {
            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(WAKE_AT, SLEEP_AT, null)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_SLEEP_PERIOD);
            verifyNoInteractions(sleepRecordRepository);
        }

        @Test
        @DisplayName("실패: 24시간 초과면 400")
        void fail_tooLong() {
            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, SLEEP_AT.plusHours(25), null)))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_SLEEP_PERIOD);
        }

        @Test
        @DisplayName("실패: 회원 없음")
        void fail_memberNotFound() {
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE)).thenReturn(false);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new SleepRecordCreateRequest(SLEEP_AT, WAKE_AT, null)))
                    .isInstanceOf(MemberNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("조회")
    class Read {

        @Test
        @DisplayName("성공: 날짜별 조회")
        void success_byDate() {
            when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE))
                    .thenReturn(Optional.of(savedRecord(me, 10L, SLEEP_AT, WAKE_AT)));

            assertThat(sleepRecordService.getSleepRecordByDate(MEMBER_ID, RECORD_DATE).sleepRecordId()).isEqualTo(10L);
        }

        @Test
        @DisplayName("실패: 그 날 기록이 없으면 404")
        void fail_byDateNotFound() {
            when(sleepRecordRepository.findByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> sleepRecordService.getSleepRecordByDate(MEMBER_ID, RECORD_DATE))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_NOT_FOUND);
        }

        @Test
        @DisplayName("성공: 기간 조회 (양 끝 포함, 최대 366일)")
        void success_range() {
            LocalDate from = LocalDate.of(2026, 1, 1);
            LocalDate to = LocalDate.of(2027, 1, 1); // 366일
            when(sleepRecordRepository.findByMember_MemberIdAndRecordDateBetweenOrderByRecordDateAsc(MEMBER_ID, from, to))
                    .thenReturn(List.of(savedRecord(me, 10L, SLEEP_AT, WAKE_AT)));

            assertThat(sleepRecordService.getSleepRecords(MEMBER_ID, from, to)).hasSize(1);
        }

        @Test
        @DisplayName("실패: from > to 또는 366일 초과면 400")
        void fail_invalidRange() {
            assertThatThrownBy(() -> sleepRecordService.getSleepRecords(MEMBER_ID,
                    LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 29)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_SLEEP_QUERY_RANGE);
            assertThatThrownBy(() -> sleepRecordService.getSleepRecords(MEMBER_ID,
                    LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 2)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_SLEEP_QUERY_RANGE);
            verifyNoInteractions(sleepRecordRepository);
        }
    }

    @Nested
    @DisplayName("수정")
    class Update {

        @Test
        @DisplayName("성공: 같은 날짜 안에서 시각·개운함 변경")
        void success_sameDate() {
            // given
            SleepRecord record = savedRecord(me, 10L, SLEEP_AT, WAKE_AT);
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.of(record));
            when(sleepRecordRepository.saveAndFlush(record)).thenReturn(record);

            // when
            SleepRecordResponse response = sleepRecordService.updateSleepRecord(MEMBER_ID, 10L,
                    new SleepRecordUpdateRequest(SLEEP_AT, WAKE_AT.plusHours(2), false));

            // then
            assertThat(response.durationMinutes()).isEqualTo(590);
            assertThat(response.evaluation()).isEqualTo(SleepEvaluation.LONG);
            assertThat(response.refreshed()).isFalse();
            verify(sleepRecordRepository, never()).existsByMember_MemberIdAndRecordDate(any(), any());
        }

        @Test
        @DisplayName("실패: 바뀐 기상 날짜에 다른 기록이 있으면 409")
        void fail_dateCollision() {
            SleepRecord record = savedRecord(me, 10L, SLEEP_AT, WAKE_AT);
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.of(record));
            when(sleepRecordRepository.existsByMember_MemberIdAndRecordDate(MEMBER_ID, RECORD_DATE.minusDays(1)))
                    .thenReturn(true);

            assertThatThrownBy(() -> sleepRecordService.updateSleepRecord(MEMBER_ID, 10L,
                    new SleepRecordUpdateRequest(SLEEP_AT.minusDays(1), WAKE_AT.minusDays(1), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_ALREADY_EXISTS);
        }

        @Test
        @DisplayName("실패: 기상 날짜(04:00 기준)가 오늘 뒤면 400 INVALID_INPUT + violations.wakeAt (생성·수정)")
        void fail_futureRecordDate() {
            SleepRecord record = savedRecord(me, 10L, SLEEP_AT, WAKE_AT);
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.of(record));
            var tomorrow = new SleepRecordUpdateRequest(SLEEP_AT.plusDays(1), WAKE_AT.plusDays(1), null);

            assertThatThrownBy(() -> sleepRecordService.updateSleepRecord(MEMBER_ID, 10L, tomorrow))
                    .isInstanceOfSatisfying(com.Hamalog.exception.validation.InvalidInputException.class, e ->
                            assertThat(e.getViolations()).containsOnlyKeys("wakeAt"));
            assertThatThrownBy(() -> sleepRecordService.createSleepRecord(MEMBER_ID,
                    new com.Hamalog.dto.sleep.request.SleepRecordCreateRequest(
                            SLEEP_AT.plusDays(1), WAKE_AT.plusDays(1), null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_INPUT);
            // 내일 03:30 기상은 오늘(04:00 기준) 기록이라 받는다
            assertThat(com.Hamalog.domain.sleep.SleepRecord.recordDateOf(RECORD_DATE.plusDays(1).atTime(3, 30)))
                    .isEqualTo(RECORD_DATE);
            assertThat(record.getRecordDate()).isEqualTo(RECORD_DATE);
        }

        @Test
        @DisplayName("실패: 다른 회원 기록은 없는 것과 같게 404")
        void fail_notOwner() {
            // 남의 기록은 회원 범위 조회에서 빠진다
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sleepRecordService.updateSleepRecord(MEMBER_ID, 10L,
                    new SleepRecordUpdateRequest(SLEEP_AT, WAKE_AT, null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_NOT_FOUND);
        }

        @Test
        @DisplayName("실패: 없는 기록은 404")
        void fail_notFound() {
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sleepRecordService.updateSleepRecord(MEMBER_ID, 10L,
                    new SleepRecordUpdateRequest(SLEEP_AT, WAKE_AT, null)))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("삭제")
    class Delete {

        @Test
        @DisplayName("성공: 본인 기록 삭제")
        void success() {
            SleepRecord record = savedRecord(me, 10L, SLEEP_AT, WAKE_AT);
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.of(record));

            sleepRecordService.deleteSleepRecord(MEMBER_ID, 10L);

            verify(sleepRecordRepository).delete(record);
        }

        @Test
        @DisplayName("실패: 다른 회원 기록은 404, 삭제하지 않음")
        void fail_notOwner() {
            // 남의 기록은 회원 범위 조회에서 빠진다
            when(sleepRecordRepository.findBySleepRecordIdAndMember_MemberId(10L, MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sleepRecordService.deleteSleepRecord(MEMBER_ID, 10L))
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SLEEP_RECORD_NOT_FOUND);
            verify(sleepRecordRepository, never()).delete(any());
        }
    }
}
