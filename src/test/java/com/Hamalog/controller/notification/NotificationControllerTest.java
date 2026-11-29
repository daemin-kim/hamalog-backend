package com.Hamalog.controller.notification;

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
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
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
        mockMvc = MockMvcBuilders.standaloneSetup(notificationController)
                .setCustomArgumentResolvers(new MockCustomUserDetailsArgumentResolver())
                .build();
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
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

    @Nested
    @DisplayName("알림 설정 조회")
    class GetNotificationSettings {

        @Test
        @DisplayName("성공: 알림 설정 조회")
        void success() throws Exception {
            NotificationSettingsResponse response = new NotificationSettingsResponse(
                    1L, 1L, true, true, 10, false, LocalTime.of(21, 0),
                    false, LocalTime.of(23, 0), LocalTime.of(7, 0),
                    LocalDateTime.now(), null
            );

            when(notificationSettingsService.getSettings(1L)).thenReturn(response);

            mockMvc.perform(get("/notification/settings"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.notificationSettingsId").value(1))
                    .andExpect(jsonPath("$.pushEnabled").value(true))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(true));

            verify(notificationSettingsService).getSettings(1L);
        }
    }

    @Nested
    @DisplayName("알림 설정 수정")
    class UpdateNotificationSettings {

        @Test
        @DisplayName("성공: 알림 설정 수정")
        void success() throws Exception {
            NotificationSettingsUpdateRequest request = new NotificationSettingsUpdateRequest(
                    true, true, 15, true, LocalTime.of(20, 0),
                    true, LocalTime.of(22, 0), LocalTime.of(8, 0)
            );

            NotificationSettingsResponse response = new NotificationSettingsResponse(
                    1L, 1L, true, true, 15, true, LocalTime.of(20, 0),
                    true, LocalTime.of(22, 0), LocalTime.of(8, 0),
                    LocalDateTime.now(), LocalDateTime.now()
            );

            when(notificationSettingsService.updateSettings(eq(1L), any(NotificationSettingsUpdateRequest.class)))
                    .thenReturn(response);

            mockMvc.perform(put("/notification/settings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.medicationReminderMinutesBefore").value(15))
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(true));

            verify(notificationSettingsService).updateSettings(eq(1L), any(NotificationSettingsUpdateRequest.class));
        }
    }
}
