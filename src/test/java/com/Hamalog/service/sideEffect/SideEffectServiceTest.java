package com.Hamalog.service.sideEffect;

import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.custom;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.member;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.system;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.activity.LogicalDateRange;
import com.Hamalog.domain.events.DomainEventPublisher;
import com.Hamalog.domain.events.sideEffect.SideEffectRecordCreated;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest.SideEffectItem;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordListResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse.SideEffectDetailResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.member.MemberNotFoundException;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("증상 기록 서비스 테스트")
class SideEffectServiceTest {

    @Mock
    private SideEffectRepository sideEffectRepository;

    @Mock
    private SideEffectRecordRepository sideEffectRecordRepository;

    @Mock
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private MedicationScheduleRepository medicationScheduleRepository;

    @Mock
    private DomainEventPublisher domainEventPublisher;

    @InjectMocks
    private SideEffectService sideEffectService;

    private static final long MEMBER_ID = 1L;
    private static final long OTHER_MEMBER_ID = 2L;

    private Member me;
    private Member other;
    private SideEffect headache;
    private SideEffect nausea;

    @BeforeEach
    void setUp() {
        me = member(MEMBER_ID);
        other = member(OTHER_MEMBER_ID);
        headache = system(SystemSideEffect.HEADACHE, 9L);
        nausea = system(SystemSideEffect.NAUSEA, 7L);
    }

    private static SideEffectRecordRequest requestOf(SideEffectItem... items) {
        return new SideEffectRecordRequest(null, List.of(items));
    }

    private void givenRecordSaveAssignsId(long recordId) {
        when(sideEffectRecordRepository.save(any(SideEffectRecord.class))).thenAnswer(invocation -> {
            SideEffectRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "sideEffectRecordId", recordId);
            return record;
        });
    }

    @Nested
    @DisplayName("증상 기록 생성")
    class CreateRecord {

        @Test
        @DisplayName("성공: 토큰 회원·서버 시각으로 기록하고 항목·이벤트를 저장한다")
        void success_withSystemSideEffects() {
            // given
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.findAllById(List.of(9L, 7L))).thenReturn(List.of(headache, nausea));
            givenRecordSaveAssignsId(100L);

            // when
            SideEffectRecordResponse response = sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(9L, 3), new SideEffectItem(7L, 1)));

            // then
            ArgumentCaptor<SideEffectRecord> recordCaptor = ArgumentCaptor.forClass(SideEffectRecord.class);
            verify(sideEffectRecordRepository).save(recordCaptor.capture());
            assertThat(recordCaptor.getValue().getMember()).isSameAs(me);
            assertThat(recordCaptor.getValue().getCreatedAt()).isCloseTo(LocalDateTime.now(), within(5, ChronoUnit.SECONDS));
            verify(sideEffectSideEffectRecordRepository, times(2)).save(any(SideEffectSideEffectRecord.class));

            assertThat(response.sideEffectRecordId()).isEqualTo(100L);
            assertThat(response.memberId()).isEqualTo(MEMBER_ID);
            assertThat(response.sideEffects()).extracting(SideEffectRecordResponse.SideEffectDetailResponse::code)
                    .containsExactly("HEADACHE", "NAUSEA");
            assertThat(response.sideEffects()).extracting(SideEffectRecordResponse.SideEffectDetailResponse::degree)
                    .containsExactly(3, 1);

            ArgumentCaptor<SideEffectRecordCreated> eventCaptor = ArgumentCaptor.forClass(SideEffectRecordCreated.class);
            verify(domainEventPublisher).publish(eventCaptor.capture());
            assertThat(eventCaptor.getValue().getMemberId()).isEqualTo(MEMBER_ID);
            assertThat(eventCaptor.getValue().getMaxDegree()).isEqualTo(3);
        }

        @Test
        @DisplayName("성공: 본인의 사용자 정의 증상은 기록할 수 있다")
        void success_withOwnCustomSideEffect() {
            // given
            SideEffect mine = custom(me, "충동 조절 안됨", 41L);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.findAllById(List.of(41L))).thenReturn(List.of(mine));
            givenRecordSaveAssignsId(101L);

            // when
            SideEffectRecordResponse response = sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(41L, 2)));

            // then
            assertThat(response.sideEffects()).singleElement()
                    .satisfies(detail -> {
                        assertThat(detail.isCustom()).isTrue();
                        assertThat(detail.code()).isNull();
                        assertThat(detail.name()).isEqualTo("충동 조절 안됨");
                    });
        }

        @Test
        @DisplayName("실패: 다른 회원의 사용자 정의 증상은 없는 증상으로 취급한다")
        void fail_otherMembersCustomSideEffect() {
            // given
            SideEffect othersCustom = custom(other, "남의 증상", 42L);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.findAllById(List.of(42L))).thenReturn(List.of(othersCustom));

            // when & then
            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(42L, 1))))
                    .isInstanceOf(SideEffectNotFoundException.class);
            verify(sideEffectRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 존재하지 않는 증상 ID")
        void fail_sideEffectNotFound() {
            // given
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.findAllById(List.of(9L, 999L))).thenReturn(List.of(headache));

            // when & then
            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(9L, 1), new SideEffectItem(999L, 1))))
                    .isInstanceOf(SideEffectNotFoundException.class);
        }

        @Test
        @DisplayName("실패: 같은 증상을 두 번 넣으면 400")
        void fail_duplicateSideEffect() {
            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(9L, 1), new SideEffectItem(9L, 2))))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.DUPLICATE_SIDE_EFFECT_IN_RECORD);
            verify(sideEffectRecordRepository, never()).save(any());
        }

        @Test
        @DisplayName("실패: 심각도는 1-3 만 허용")
        void fail_degreeOutOfRange() {
            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(9L, 4))))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_SIDE_EFFECT_DEGREE);
        }

        @Test
        @DisplayName("실패: 빈 목록")
        void fail_emptyList() {
            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    new SideEffectRecordRequest(null, List.of())))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EMPTY_SIDE_EFFECT_LIST);
        }

        @Test
        @DisplayName("실패: 회원 없음")
        void fail_memberNotFound() {
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sideEffectService.createSideEffectRecord(MEMBER_ID,
                    requestOf(new SideEffectItem(9L, 1))))
                    .isInstanceOf(MemberNotFoundException.class);
        }

        @Test
        @DisplayName("성공: 다른 회원의 복약 스케줄은 연계하지 않는다")
        void success_ignoresOthersSchedule() {
            // given
            MedicationSchedule othersSchedule = org.mockito.Mockito.mock(MedicationSchedule.class);
            when(othersSchedule.getMember()).thenReturn(other);
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));
            when(sideEffectRepository.findAllById(List.of(9L))).thenReturn(List.of(headache));
            when(medicationScheduleRepository.findById(55L)).thenReturn(Optional.of(othersSchedule));
            givenRecordSaveAssignsId(102L);

            // when
            sideEffectService.createSideEffectRecord(MEMBER_ID,
                    new SideEffectRecordRequest(55L, List.of(new SideEffectItem(9L, 1))));

            // then
            ArgumentCaptor<SideEffectRecord> recordCaptor = ArgumentCaptor.forClass(SideEffectRecord.class);
            verify(sideEffectRecordRepository).save(recordCaptor.capture());
            assertThat(recordCaptor.getValue().getLinkedMedicationSchedule()).isNull();
        }
    }

    @Nested
    @DisplayName("증상 기록 조회·삭제")
    class ReadAndDelete {

        private SideEffectRecord savedRecord(long recordId) {
            SideEffectRecord record = SideEffectRecord.builder().member(me).createdAt(LocalDateTime.now()).build();
            ReflectionTestUtils.setField(record, "sideEffectRecordId", recordId);
            return record;
        }

        private SideEffectSideEffectRecord item(SideEffectRecord record, SideEffect sideEffect, int degree) {
            return SideEffectSideEffectRecord.builder()
                    .sideEffectRecordId(record.getSideEffectRecordId())
                    .sideEffectId(sideEffect.getSideEffectId())
                    .sideEffectRecord(record)
                    .sideEffect(sideEffect)
                    .degree(degree)
                    .build();
        }

        @Test
        @DisplayName("성공: 상세 조회는 항목의 code·isCustom 을 포함한다")
        void success_getRecord() {
            // given
            SideEffectRecord record = savedRecord(100L);
            when(sideEffectRecordRepository.findByIdWithMember(100L)).thenReturn(Optional.of(record));
            when(sideEffectSideEffectRecordRepository.findBySideEffectRecordIdWithSideEffect(100L))
                    .thenReturn(List.of(item(record, headache, 2)));

            // when
            SideEffectRecordResponse response = sideEffectService.getSideEffectRecord(100L);

            // then
            assertThat(response.memberId()).isEqualTo(MEMBER_ID);
            assertThat(response.sideEffects()).singleElement()
                    .satisfies(detail -> {
                        assertThat(detail.code()).isEqualTo("HEADACHE");
                        assertThat(detail.isCustom()).isFalse();
                        assertThat(detail.degree()).isEqualTo(2);
                    });
        }

        @Test
        @DisplayName("실패: 없는 기록 상세 조회")
        void fail_getRecordNotFound() {
            when(sideEffectRecordRepository.findByIdWithMember(100L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> sideEffectService.getSideEffectRecord(100L))
                    .isInstanceOf(SideEffectNotFoundException.class);
        }

        @Test
        @DisplayName("성공: 목록 조회는 페이지 크기를 100 으로 제한한다")
        void success_listCapsPageSize() {
            // given
            SideEffectRecord record = savedRecord(100L);
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(sideEffectRecordRepository.findByMember_MemberIdOrderByCreatedAtDesc(MEMBER_ID, PageRequest.of(0, 100)))
                    .thenReturn(new PageImpl<>(List.of(record), PageRequest.of(0, 100), 1));
            when(sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(List.of(100L)))
                    .thenReturn(List.of(item(record, nausea, 1)));

            // when
            SideEffectRecordListResponse response = sideEffectService.getSideEffectRecords(MEMBER_ID, 0, 500);

            // then
            assertThat(response.records()).hasSize(1);
            assertThat(response.pageSize()).isEqualTo(100);
            assertThat(response.records().get(0).sideEffects()).extracting(SideEffectDetailResponse::code)
                    .containsExactly("NAUSEA");
        }

        @Test
        @DisplayName("성공: 날짜를 주면 그날 04:00 ~ 다음날 04:00 기록만 조회한다")
        void success_listFilteredByLogicalDate() {
            // given
            LocalDate date = LocalDate.of(2026, 11, 29);
            SideEffectRecord record = savedRecord(100L);
            when(memberRepository.existsById(MEMBER_ID)).thenReturn(true);
            when(sideEffectRecordRepository.findByMemberIdAndCreatedAtRange(
                    MEMBER_ID, date.atTime(4, 0), date.plusDays(1).atTime(4, 0), PageRequest.of(0, 20)))
                    .thenReturn(new PageImpl<>(List.of(record), PageRequest.of(0, 20), 1));
            when(sideEffectSideEffectRecordRepository.findByRecordIdsWithSideEffect(List.of(100L)))
                    .thenReturn(List.of(item(record, headache, 3)));

            // when
            SideEffectRecordListResponse response = sideEffectService.getSideEffectRecords(
                    MEMBER_ID, 0, 20, SideEffectService.listRangeOf(date, null, null));

            // then
            assertThat(response.records()).singleElement()
                    .satisfies(r -> assertThat(r.sideEffects()).extracting(SideEffectDetailResponse::degree)
                            .containsExactly(3));
            verify(sideEffectRecordRepository, never()).findByMember_MemberIdOrderByCreatedAtDesc(any(), any());
        }

        @Test
        @DisplayName("기간 해석: 없음 → 전체, from·to → 기간, 잘못된 조합·366일 초과 → INVALID_QUERY_RANGE")
        void listRangeOf() {
            LocalDate d = LocalDate.of(2026, 11, 29);

            assertThat(SideEffectService.listRangeOf(null, null, null)).isNull();
            assertThat(SideEffectService.listRangeOf(null, d.minusDays(6), d))
                    .isEqualTo(LogicalDateRange.of(d.minusDays(6), d));
            assertThat(SideEffectService.listRangeOf(null, d.minusDays(365), d).days()).isEqualTo(366);

            for (Runnable invalid : List.<Runnable>of(
                    () -> SideEffectService.listRangeOf(d, d, d),
                    () -> SideEffectService.listRangeOf(null, d, null),
                    () -> SideEffectService.listRangeOf(null, d, d.minusDays(1)),
                    () -> SideEffectService.listRangeOf(null, d.minusDays(366), d))) {
                assertThatThrownBy(invalid::run)
                        .isInstanceOf(CustomException.class)
                        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_QUERY_RANGE);
            }
        }

        @Test
        @DisplayName("성공: 본인 기록 삭제 시 항목도 함께 지운다")
        void success_delete() {
            // given
            when(sideEffectRecordRepository.existsByIdAndMemberId(100L, MEMBER_ID)).thenReturn(true);

            // when
            sideEffectService.deleteSideEffectRecord(100L, MEMBER_ID);

            // then
            verify(sideEffectSideEffectRecordRepository).deleteBySideEffectRecordId(100L);
            verify(sideEffectRecordRepository).deleteById(100L);
        }

        @Test
        @DisplayName("실패: 다른 회원 기록 삭제는 404")
        void fail_deleteOthersRecord() {
            when(sideEffectRecordRepository.existsByIdAndMemberId(100L, MEMBER_ID)).thenReturn(false);

            assertThatThrownBy(() -> sideEffectService.deleteSideEffectRecord(100L, MEMBER_ID))
                    .isInstanceOf(SideEffectNotFoundException.class);
            verify(sideEffectRecordRepository, never()).deleteById(any());
        }

        @Test
        @DisplayName("isOwner: loginId 가 같으면 true")
        void isOwner() {
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(me));

            assertThat(sideEffectService.isOwner(MEMBER_ID, me.getLoginId())).isTrue();
            assertThat(sideEffectService.isOwner(MEMBER_ID, "someone@else.com")).isFalse();
            assertThat(sideEffectService.isOwner(null, me.getLoginId())).isFalse();
        }
    }
}
