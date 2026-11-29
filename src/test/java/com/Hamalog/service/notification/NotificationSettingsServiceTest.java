package com.Hamalog.service.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.events.DomainEventPublisher;
import com.Hamalog.domain.events.notification.NotificationSettingsUpdated;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.notification.NotificationSettings;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationSettingsService 테스트")
class NotificationSettingsServiceTest {

    private static final Long MEMBER_ID = 1L;

    @Mock
    private NotificationSettingsRepository notificationSettingsRepository;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private DomainEventPublisher domainEventPublisher;

    @InjectMocks
    private NotificationSettingsService notificationSettingsService;

    private Member member;
    private NotificationSettings notificationSettings;

    @BeforeEach
    void setUp() {
        member = Member.builder()
                .memberId(MEMBER_ID)
                .loginId("user@example.com")
                .password("encodedPassword")
                .name("홍길동")
                .nickName("길동이")
                .phoneNumber("01012345678")
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now())
                .version(0L)
                .build();

        notificationSettings = new NotificationSettings(member);
    }

    private static NotificationSettingsUpdateRequest emptyRequest() {
        return new NotificationSettingsUpdateRequest(null, null, null, null, null, null, null, null, null);
    }

    @Nested
    @DisplayName("알림 설정 조회")
    class GetSettings {

        @Test
        @DisplayName("성공: 저장된 설정을 그대로 반환하고 새로 만들지 않는다")
        void success_existingSettings() {
            // given
            notificationSettings.updateSettings(null, false, true, true, LocalTime.of(22, 30), null, null, null, null);
            when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID))
                    .thenReturn(Optional.of(notificationSettings));

            // when
            NotificationSettingsResponse response = notificationSettingsService.getSettings(MEMBER_ID);

            // then
            assertThat(response.memberId()).isEqualTo(MEMBER_ID);
            assertThat(response.medicationReminderEnabled()).isFalse();
            assertThat(response.showMedicationName()).isTrue();
            assertThat(response.diaryReminderEnabled()).isTrue();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(22, 30));
            verify(notificationSettingsRepository, never()).save(any());
            verifyNoInteractions(memberRepository);
        }

        @Test
        @DisplayName("성공: 설정이 없으면 D3 기본값으로 만들어 저장한다")
        void success_createsDefaultsWhenMissing() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
            when(notificationSettingsRepository.save(any(NotificationSettings.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            // when
            NotificationSettingsResponse response = notificationSettingsService.getSettings(MEMBER_ID);

            // then
            assertThat(response.doseAlarmEnabled()).isTrue();
            assertThat(response.medicationReminderEnabled()).isTrue();
            assertThat(response.showMedicationName()).isFalse();
            assertThat(response.diaryReminderEnabled()).isFalse();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(21, 0));
            assertThat(response.symptomReminderEnabled()).isFalse();
            assertThat(response.symptomReminderTime()).isEqualTo(LocalTime.of(20, 0));
            assertThat(response.sleepReminderEnabled()).isFalse();
            assertThat(response.sleepReminderTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(response.createdAt()).isNotNull();
            assertThat(response.updatedAt()).isNull();
            verify(notificationSettingsRepository).save(any(NotificationSettings.class));
            verifyNoInteractions(domainEventPublisher);
        }

        @Test
        @DisplayName("실패: 회원이 없으면 MEMBER_NOT_FOUND")
        void fail_memberNotFound() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> notificationSettingsService.getSettings(MEMBER_ID))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
            verify(notificationSettingsRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("알림 설정 수정")
    class UpdateSettings {

        @BeforeEach
        void givenExistingSettings() {
            lenient().when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID))
                    .thenReturn(Optional.of(notificationSettings));
            lenient().when(notificationSettingsRepository.save(any(NotificationSettings.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
        }

        @Test
        @DisplayName("성공: 보낸 항목만 바뀌고 나머지는 그대로다")
        void success_partialUpdate() {
            // given — 증상 기록 알림만 켜고 시각 지정
            var request = new NotificationSettingsUpdateRequest(
                    null, null, null, null, null, true, LocalTime.of(19, 30), null, null);

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            assertThat(response.symptomReminderEnabled()).isTrue();
            assertThat(response.symptomReminderTime()).isEqualTo(LocalTime.of(19, 30));
            assertThat(response.doseAlarmEnabled()).isTrue();
            assertThat(response.medicationReminderEnabled()).isTrue();
            assertThat(response.showMedicationName()).isFalse();
            assertThat(response.diaryReminderEnabled()).isFalse();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(21, 0));
            assertThat(response.sleepReminderEnabled()).isFalse();
            assertThat(response.sleepReminderTime()).isEqualTo(LocalTime.of(9, 0));
            assertThat(response.updatedAt()).isNotNull();
        }

        @Test
        @DisplayName("성공: 알림을 꺼도 시각은 남는다 (다시 켤 때 이전 시각으로 열기)")
        void success_turnOffKeepsTime() {
            // given
            notificationSettings.updateSettings(null, null, null, null, null, null, null, true, LocalTime.of(7, 15));
            var request = new NotificationSettingsUpdateRequest(null, null, null, null, null, null, null, false, null);

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            assertThat(response.sleepReminderEnabled()).isFalse();
            assertThat(response.sleepReminderTime()).isEqualTo(LocalTime.of(7, 15));
        }

        @Test
        @DisplayName("성공: 복용 시간 알림을 꺼도 리마인드·약 이름 값은 그대로 둔다 (비활성 표시는 앱이 처리)")
        void success_doseAlarmOffKeepsDependentValues() {
            // given
            notificationSettings.updateSettings(null, null, true, null, null, null, null, null, null);
            var request = new NotificationSettingsUpdateRequest(false, null, null, null, null, null, null, null, null);

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            assertThat(response.doseAlarmEnabled()).isFalse();
            assertThat(response.medicationReminderEnabled()).isTrue();
            assertThat(response.showMedicationName()).isTrue();
        }

        @Test
        @DisplayName("성공: 모든 항목을 한 번에 바꾼다")
        void success_updateAll() {
            // given
            var request = new NotificationSettingsUpdateRequest(
                    false, false, true,
                    true, LocalTime.of(22, 0),
                    true, LocalTime.of(18, 5),
                    true, LocalTime.of(8, 30));

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            assertThat(response.doseAlarmEnabled()).isFalse();
            assertThat(response.medicationReminderEnabled()).isFalse();
            assertThat(response.showMedicationName()).isTrue();
            assertThat(response.diaryReminderEnabled()).isTrue();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(22, 0));
            assertThat(response.symptomReminderEnabled()).isTrue();
            assertThat(response.symptomReminderTime()).isEqualTo(LocalTime.of(18, 5));
            assertThat(response.sleepReminderEnabled()).isTrue();
            assertThat(response.sleepReminderTime()).isEqualTo(LocalTime.of(8, 30));
        }

        @Test
        @DisplayName("성공: 바뀐 설정 전체를 담아 NotificationSettingsUpdated 이벤트를 발행한다")
        void success_publishesEvent() {
            // given
            var request = new NotificationSettingsUpdateRequest(
                    null, null, true, true, LocalTime.of(21, 30), null, null, null, null);

            // when
            notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            ArgumentCaptor<NotificationSettingsUpdated> captor = ArgumentCaptor.forClass(NotificationSettingsUpdated.class);
            verify(domainEventPublisher).publish(captor.capture());
            NotificationSettingsUpdated event = captor.getValue();
            assertThat(event.getMemberId()).isEqualTo(MEMBER_ID);
            assertThat(event.getMemberLoginId()).isEqualTo("user@example.com");
            assertThat(event.getAggregateId()).isEqualTo("1");
            assertThat(event.getDoseAlarmEnabled()).isTrue();
            assertThat(event.getMedicationReminderEnabled()).isTrue();
            assertThat(event.getShowMedicationName()).isTrue();
            assertThat(event.getDiaryReminderEnabled()).isTrue();
            assertThat(event.getDiaryReminderTime()).isEqualTo(LocalTime.of(21, 30));
            assertThat(event.getSymptomReminderEnabled()).isFalse();
            assertThat(event.getSymptomReminderTime()).isEqualTo(LocalTime.of(20, 0));
            assertThat(event.getSleepReminderEnabled()).isFalse();
            assertThat(event.getSleepReminderTime()).isEqualTo(LocalTime.of(9, 0));
        }

        @Test
        @DisplayName("성공: 빈 요청은 값을 바꾸지 않는다")
        void success_emptyRequestKeepsValues() {
            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, emptyRequest());

            // then
            assertThat(response.medicationReminderEnabled()).isTrue();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(21, 0));
            assertThat(response.symptomReminderTime()).isEqualTo(LocalTime.of(20, 0));
            assertThat(response.sleepReminderTime()).isEqualTo(LocalTime.of(9, 0));
        }

        @Test
        @DisplayName("성공: 설정이 없으면 기본값으로 만든 뒤 수정한다")
        void success_createsThenUpdatesWhenMissing() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
            var request = new NotificationSettingsUpdateRequest(null, null, null, true, null, null, null, null, null);

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(MEMBER_ID, request);

            // then
            assertThat(response.diaryReminderEnabled()).isTrue();
            assertThat(response.diaryReminderTime()).isEqualTo(LocalTime.of(21, 0));
            verify(notificationSettingsRepository, times(2)).save(any(NotificationSettings.class));
        }

        @Test
        @DisplayName("실패: 설정도 회원도 없으면 MEMBER_NOT_FOUND, 이벤트 없음")
        void fail_memberNotFound() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(MEMBER_ID)).thenReturn(Optional.empty());
            when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> notificationSettingsService.updateSettings(MEMBER_ID, emptyRequest()))
                    .isInstanceOf(CustomException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
            verifyNoInteractions(domainEventPublisher);
        }
    }
}
