package com.Hamalog.controller.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.notification.NotificationSettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationController 테스트")
class NotificationControllerTest {

    private MockMvc mockMvc;

    @Mock
    private NotificationSettingsService notificationSettingsService;

    @InjectMocks
    private NotificationController notificationController;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        // 운영(Spring Boot)과 같게 시각을 "HH:mm:ss" 문자열로 직렬화
        objectMapper = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        mockMvc = MockMvcBuilders.standaloneSetup(notificationController)
                .setCustomArgumentResolvers(new MockCustomUserDetailsArgumentResolver())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    private static class MockCustomUserDetailsArgumentResolver implements HandlerMethodArgumentResolver {

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(AuthenticationPrincipal.class) &&
                    CustomUserDetails.class.isAssignableFrom(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                       NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            Member mockMember = mock(Member.class);
            lenient().when(mockMember.getMemberId()).thenReturn(1L);

            CustomUserDetails mockUserDetails = mock(CustomUserDetails.class);
            lenient().when(mockUserDetails.getMember()).thenReturn(mockMember);
            return mockUserDetails;
        }
    }

    private static NotificationSettingsResponse defaultResponse() {
        return new NotificationSettingsResponse(
                1L, 1L,
                true, true, false,
                false, LocalTime.of(21, 0),
                false, LocalTime.of(20, 0),
                false, LocalTime.of(9, 0),
                LocalDateTime.of(2026, 11, 29, 10, 0), null
        );
    }

    @Nested
    @DisplayName("알림 설정 조회")
    class GetNotificationSettings {

        @Test
        @DisplayName("성공: 로컬 알림용 설정만 내려가고 서버 푸시 전용 항목은 없다")
        void success() throws Exception {
            when(notificationSettingsService.getSettings(1L)).thenReturn(defaultResponse());

            mockMvc.perform(get("/notification/settings"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.notificationSettingsId").value(1))
                    .andExpect(jsonPath("$.memberId").value(1))
                    .andExpect(jsonPath("$.doseAlarmEnabled").value(true))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(true))
                    .andExpect(jsonPath("$.showMedicationName").value(false))
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(false))
                    .andExpect(jsonPath("$.diaryReminderTime").value("21:00:00"))
                    .andExpect(jsonPath("$.symptomReminderEnabled").value(false))
                    .andExpect(jsonPath("$.symptomReminderTime").value("20:00:00"))
                    .andExpect(jsonPath("$.sleepReminderEnabled").value(false))
                    .andExpect(jsonPath("$.sleepReminderTime").value("09:00:00"))
                    .andExpect(jsonPath("$.pushEnabled").doesNotExist())
                    .andExpect(jsonPath("$.medicationReminderMinutesBefore").doesNotExist())
                    .andExpect(jsonPath("$.quietHoursEnabled").doesNotExist());

            verify(notificationSettingsService).getSettings(1L);
        }
    }

    @Nested
    @DisplayName("알림 설정 수정")
    class UpdateNotificationSettings {

        @Test
        @DisplayName("성공: 보낸 항목만 요청에 담기고 HH:mm 시각을 받는다")
        void success_partialWithHourMinute() throws Exception {
            when(notificationSettingsService.updateSettings(eq(1L), any(NotificationSettingsUpdateRequest.class)))
                    .thenReturn(defaultResponse());

            mockMvc.perform(put("/notification/settings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"symptomReminderEnabled": true, "symptomReminderTime": "19:30"}
                                    """))
                    .andExpect(status().isOk());

            ArgumentCaptor<NotificationSettingsUpdateRequest> captor =
                    ArgumentCaptor.forClass(NotificationSettingsUpdateRequest.class);
            verify(notificationSettingsService).updateSettings(eq(1L), captor.capture());
            NotificationSettingsUpdateRequest request = captor.getValue();
            assertThat(request.symptomReminderEnabled()).isTrue();
            assertThat(request.symptomReminderTime()).isEqualTo(LocalTime.of(19, 30));
            assertThat(request.doseAlarmEnabled()).isNull();
            assertThat(request.medicationReminderEnabled()).isNull();
            assertThat(request.showMedicationName()).isNull();
            assertThat(request.diaryReminderEnabled()).isNull();
            assertThat(request.diaryReminderTime()).isNull();
            assertThat(request.sleepReminderEnabled()).isNull();
            assertThat(request.sleepReminderTime()).isNull();
        }

        @Test
        @DisplayName("성공: 수정된 설정 전체를 응답한다")
        void success_returnsUpdatedSettings() throws Exception {
            NotificationSettingsUpdateRequest request = new NotificationSettingsUpdateRequest(
                    false, false, true, true, LocalTime.of(22, 0), true, LocalTime.of(18, 5), true, LocalTime.of(8, 30));
            NotificationSettingsResponse response = new NotificationSettingsResponse(
                    1L, 1L,
                    false, false, true,
                    true, LocalTime.of(22, 0),
                    true, LocalTime.of(18, 5),
                    true, LocalTime.of(8, 30),
                    LocalDateTime.of(2026, 11, 29, 10, 0), LocalDateTime.of(2026, 11, 29, 11, 0)
            );
            when(notificationSettingsService.updateSettings(eq(1L), any(NotificationSettingsUpdateRequest.class)))
                    .thenReturn(response);

            mockMvc.perform(put("/notification/settings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.doseAlarmEnabled").value(false))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(false))
                    .andExpect(jsonPath("$.showMedicationName").value(true))
                    .andExpect(jsonPath("$.diaryReminderTime").value("22:00:00"))
                    .andExpect(jsonPath("$.symptomReminderTime").value("18:05:00"))
                    .andExpect(jsonPath("$.sleepReminderEnabled").value(true))
                    .andExpect(jsonPath("$.sleepReminderTime").value("08:30:00"));
        }

        @Test
        @DisplayName("실패: 시각 형식이 잘못되면 400, 서비스는 호출하지 않는다")
        void fail_invalidTime() throws Exception {
            mockMvc.perform(put("/notification/settings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"diaryReminderTime": "25:00"}
                                    """))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(notificationSettingsService);
        }
    }
}
