package com.Hamalog.service.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.events.DomainEventPublisher;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.notification.NotificationSettings;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationSettingsService 테스트")
class NotificationSettingsServiceTest {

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
                .memberId(1L)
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

    @Nested
    @DisplayName("알림 설정 조회")
    class GetSettings {

        @Test
        @DisplayName("성공: 기존 설정이 있는 경우")
        void getSettings_ExistingSettings_Success() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(1L))
                    .thenReturn(Optional.of(notificationSettings));

            // when
            NotificationSettingsResponse response = notificationSettingsService.getSettings(1L);

            // then
            assertThat(response.memberId()).isEqualTo(1L);
            assertThat(response.pushEnabled()).isTrue();
            assertThat(response.medicationReminderEnabled()).isTrue();
            assertThat(response.medicationReminderMinutesBefore()).isEqualTo(10);
        }

        @Test
        @DisplayName("성공: 설정이 없으면 기본값으로 생성")
        void getSettings_NoSettings_CreatesDefault() {
            // given
            when(notificationSettingsRepository.findByMember_MemberId(1L))
                    .thenReturn(Optional.empty());
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
            when(notificationSettingsRepository.save(any(NotificationSettings.class)))
                    .thenReturn(notificationSettings);

            // when
            NotificationSettingsResponse response = notificationSettingsService.getSettings(1L);

            // then
            assertThat(response.pushEnabled()).isTrue();
            assertThat(response.medicationReminderEnabled()).isTrue();
            verify(notificationSettingsRepository).save(any(NotificationSettings.class));
        }
    }

    @Nested
    @DisplayName("알림 설정 수정")
    class UpdateSettings {

        @Test
        @DisplayName("성공: 설정 업데이트")
        void updateSettings_Success() {
            // given
            NotificationSettingsUpdateRequest request = new NotificationSettingsUpdateRequest(
                    false, // pushEnabled
                    true,  // medicationReminderEnabled
                    15,    // medicationReminderMinutesBefore
                    true,  // diaryReminderEnabled
                    LocalTime.of(20, 0), // diaryReminderTime
                    true,  // quietHoursEnabled
                    LocalTime.of(22, 0), // quietHoursStart
                    LocalTime.of(8, 0)   // quietHoursEnd
            );

            when(notificationSettingsRepository.findByMember_MemberId(1L))
                    .thenReturn(Optional.of(notificationSettings));
            when(notificationSettingsRepository.save(any(NotificationSettings.class)))
                    .thenReturn(notificationSettings);

            // when
            NotificationSettingsResponse response = notificationSettingsService.updateSettings(1L, request);

            // then
            verify(notificationSettingsRepository).save(any(NotificationSettings.class));
        }
    }
}
