package com.Hamalog.service.sideEffect;

import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.custom;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.member;
import static com.Hamalog.service.sideEffect.SideEffectTestFixtures.system;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecentHide;
import com.Hamalog.domain.sideEffect.SystemSideEffect;
import com.Hamalog.dto.sideEffect.projection.SideEffectUsageProjection;
import com.Hamalog.dto.sideEffect.response.RecentSideEffectResponse;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecentHideRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("최근 & MY 증상 서비스 테스트")
class RecentSideEffectServiceTest {

    @Mock
    private SideEffectRepository sideEffectRepository;

    @Mock
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    @Mock
    private SideEffectRecentHideRepository sideEffectRecentHideRepository;

    @Mock
    private MemberRepository memberRepository;

    @org.mockito.Spy
    private com.Hamalog.service.common.TransactionRunner transactionRunner =
            com.Hamalog.service.common.TestTransactions.runner();

    /** 업무 시각은 주입받은 Clock 으로 읽는다 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    @Spy
    private Clock clock = Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private RecentSideEffectService recentSideEffectService;

    private static final long MEMBER_ID = 1L;

    private Member me;
    private Member other;
    private SideEffect headache;
    private SideEffect nausea;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        me = member(MEMBER_ID);
        other = member(2L);
        headache = system(SystemSideEffect.HEADACHE, 9L);
        nausea = system(SystemSideEffect.NAUSEA, 7L);
        now = NOW;
    }

    @Test
    @DisplayName("기간 시작 = 오늘(논리적 날짜) 포함 14일 전 날의 04:00 (하루 경계)")
    void recentWindowStart() {
        assertThat(RecentSideEffectService.recentWindowStart(LocalDate.of(2026, 11, 29)))
                .isEqualTo(LocalDateTime.of(2026, 11, 16, 4, 0));
    }

    @Nested
    @DisplayName("최근 목록 조회")
    class GetRecent {

        @Test
        @DisplayName("성공: 기록한 증상 + 최근 추가한 my 증상을 마지막 사용 최신순으로")
        void success_mergesRecordsAndCustoms() {
            // given
            SideEffect mine = custom(me, "충동 조절 안됨", 41L, now.minusHours(1));
            when(sideEffectSideEffectRecordRepository.findLastUsedSince(eq(MEMBER_ID), any())).thenReturn(List.of(
                    new SideEffectUsageProjection(9L, now.minusDays(3)),
                    new SideEffectUsageProjection(7L, now.minusMinutes(5))));
            when(sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(eq(MEMBER_ID), any()))
                    .thenReturn(List.of(mine));
            when(sideEffectRecentHideRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(List.of());
            when(sideEffectRepository.findAllById(anyCollection())).thenReturn(List.of(headache, nausea, mine));

            // when
            List<RecentSideEffectResponse> result = recentSideEffectService.getRecentSideEffects(MEMBER_ID);

            // then
            assertThat(result).extracting(RecentSideEffectResponse::sideEffectId).containsExactly(7L, 41L, 9L);
            assertThat(result.get(1).isCustom()).isTrue();
            assertThat(result.get(2).lastUsedAt()).isEqualTo(now.minusDays(3));
        }

        @Test
        @DisplayName("성공: my 증상은 추가 시각과 기록 시각 중 늦은 쪽이 마지막 사용 시각")
        void success_customUsesLaterOfCreatedAndRecorded() {
            // given
            SideEffect mine = custom(me, "충동 조절 안됨", 41L, now.minusDays(2));
            when(sideEffectSideEffectRecordRepository.findLastUsedSince(eq(MEMBER_ID), any()))
                    .thenReturn(List.of(new SideEffectUsageProjection(41L, now.minusHours(2))));
            when(sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(eq(MEMBER_ID), any()))
                    .thenReturn(List.of(mine));
            when(sideEffectRecentHideRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(List.of());
            when(sideEffectRepository.findAllById(anyCollection())).thenReturn(List.of(mine));

            // when
            List<RecentSideEffectResponse> result = recentSideEffectService.getRecentSideEffects(MEMBER_ID);

            // then
            assertThat(result).singleElement()
                    .satisfies(item -> assertThat(item.lastUsedAt()).isEqualTo(now.minusHours(2)));
        }

        @Test
        @DisplayName("성공: 숨긴 증상은 빠지고, 숨긴 뒤 다시 기록한 증상은 다시 보인다")
        void success_appliesHide() {
            // given
            when(sideEffectSideEffectRecordRepository.findLastUsedSince(eq(MEMBER_ID), any())).thenReturn(List.of(
                    new SideEffectUsageProjection(9L, now.minusDays(1)),
                    new SideEffectUsageProjection(7L, now.minusMinutes(1))));
            when(sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(eq(MEMBER_ID), any()))
                    .thenReturn(List.of());
            when(sideEffectRecentHideRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(List.of(
                    new SideEffectRecentHide(me, headache, now.minusHours(1)),   // 숨긴 뒤 안 씀 → 제외
                    new SideEffectRecentHide(me, nausea, now.minusHours(1))));   // 숨긴 뒤 다시 씀 → 표시
            when(sideEffectRepository.findAllById(anyCollection())).thenReturn(List.of(nausea));

            // when
            List<RecentSideEffectResponse> result = recentSideEffectService.getRecentSideEffects(MEMBER_ID);

            // then
            assertThat(result).extracting(RecentSideEffectResponse::code).containsExactly("NAUSEA");
        }

        @Test
        @DisplayName("성공: 다른 회원의 my 증상은 (혹시 섞여 들어와도) 내보내지 않는다")
        void success_filtersInaccessible() {
            // given
            SideEffect othersCustom = custom(other, "남의 증상", 42L);
            when(sideEffectSideEffectRecordRepository.findLastUsedSince(eq(MEMBER_ID), any()))
                    .thenReturn(List.of(new SideEffectUsageProjection(42L, now)));
            when(sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(eq(MEMBER_ID), any()))
                    .thenReturn(List.of());
            when(sideEffectRecentHideRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(List.of());
            when(sideEffectRepository.findAllById(anyCollection())).thenReturn(List.of(othersCustom));

            // when & then
            assertThat(recentSideEffectService.getRecentSideEffects(MEMBER_ID)).isEmpty();
        }

        @Test
        @DisplayName("성공: 최근 사용이 없으면 빈 목록 (추가 조회 없음)")
        void success_empty() {
            // given
            when(sideEffectSideEffectRecordRepository.findLastUsedSince(eq(MEMBER_ID), any())).thenReturn(List.of());
            when(sideEffectRepository.findByMember_MemberIdAndCreatedAtGreaterThanEqual(eq(MEMBER_ID), any()))
                    .thenReturn(List.of());

            // when & then
            assertThat(recentSideEffectService.getRecentSideEffects(MEMBER_ID)).isEmpty();
            verify(sideEffectRepository, never()).findAllById(anyCollection());
        }
    }

    @Nested
    @DisplayName("최근 목록에서 숨기기")
    class Hide {

        @Test
        @DisplayName("성공: 처음 숨기면 숨김 행을 만든다")
        void success_createsHide() {
            // given
            when(sideEffectRepository.findById(9L)).thenReturn(Optional.of(headache));
            when(sideEffectRecentHideRepository.updateHiddenAt(eq(MEMBER_ID), eq(9L), any())).thenReturn(0);
            when(memberRepository.getReferenceById(MEMBER_ID)).thenReturn(me);
            when(sideEffectRepository.getReferenceById(9L)).thenReturn(headache);

            // when
            recentSideEffectService.hideFromRecent(MEMBER_ID, 9L);

            // then
            ArgumentCaptor<SideEffectRecentHide> captor = ArgumentCaptor.forClass(SideEffectRecentHide.class);
            verify(sideEffectRecentHideRepository).saveAndFlush(captor.capture());
            assertThat(captor.getValue().getSideEffect()).isSameAs(headache);
            assertThat(captor.getValue().getMember()).isSameAs(me);
        }

        @Test
        @DisplayName("성공: 이미 숨긴 증상은 숨긴 시각만 갱신한다")
        void success_updatesExistingHide() {
            // given
            when(sideEffectRepository.findById(9L)).thenReturn(Optional.of(headache));
            when(sideEffectRecentHideRepository.updateHiddenAt(eq(MEMBER_ID), eq(9L), any())).thenReturn(1);

            // when
            recentSideEffectService.hideFromRecent(MEMBER_ID, 9L);

            // then
            verify(sideEffectRecentHideRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("동시에 처음 숨기기: 다른 요청이 먼저 만들어 유니크 위반이면 그 행을 갱신한다 (409 아님)")
        void concurrentFirstHideUpdatesInstead() {
            when(sideEffectRepository.findById(9L)).thenReturn(Optional.of(headache));
            when(sideEffectRecentHideRepository.updateHiddenAt(eq(MEMBER_ID), eq(9L), any())).thenReturn(0, 1);
            when(sideEffectRecentHideRepository.saveAndFlush(any())).thenThrow(
                    new org.springframework.dao.DataIntegrityViolationException("duplicate",
                            new java.sql.SQLException("Unique index or primary key violation", "23505", 23505)));

            recentSideEffectService.hideFromRecent(MEMBER_ID, 9L);

            verify(sideEffectRecentHideRepository, org.mockito.Mockito.times(2)).updateHiddenAt(eq(MEMBER_ID), eq(9L), any());
        }

        @Test
        @DisplayName("실패: 다른 회원의 my 증상은 404")
        void fail_othersCustom() {
            when(sideEffectRepository.findById(42L)).thenReturn(Optional.of(custom(other, "남의 증상", 42L)));

            assertThatThrownBy(() -> recentSideEffectService.hideFromRecent(MEMBER_ID, 42L))
                    .isInstanceOf(SideEffectNotFoundException.class);
            verify(sideEffectRecentHideRepository, never()).saveAndFlush(any());
            verify(sideEffectRecentHideRepository, never()).updateHiddenAt(any(), any(), any());
        }

        @Test
        @DisplayName("실패: 없는 증상은 404")
        void fail_notFound() {
            when(sideEffectRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> recentSideEffectService.hideFromRecent(MEMBER_ID, 999L))
                    .isInstanceOf(SideEffectNotFoundException.class);
        }
    }
}
