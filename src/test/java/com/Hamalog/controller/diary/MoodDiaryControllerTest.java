package com.Hamalog.controller.diary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.Hamalog.domain.diary.DiaryType;
import com.Hamalog.domain.diary.MoodType;
import com.Hamalog.dto.diary.request.MoodDiaryCreateRequest;
import com.Hamalog.dto.diary.response.MoodDiaryListResponse;
import com.Hamalog.dto.diary.response.MoodDiaryResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.handler.ExceptionHandlerUtils;
import com.Hamalog.handler.GlobalExceptionHandler;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.security.filter.TrustedProxyService;
import com.Hamalog.security.validation.InputValidationUtil;
import com.Hamalog.service.diary.MoodDiaryService;
import com.Hamalog.service.diary.MoodDiaryStatsService;
import com.Hamalog.support.TestPrincipals;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@DisplayName("MoodDiaryController 테스트")
class MoodDiaryControllerTest {

    @Mock
    private MoodDiaryService moodDiaryService;

    @Mock
    private MoodDiaryStatsService moodDiaryStatsService;

    @Mock
    private StructuredLogger structuredLogger;

    @Mock
    private ExceptionHandlerUtils handlerUtils;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private InputValidationUtil inputValidationUtil;

    @InjectMocks
    private MoodDiaryController moodDiaryController;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
    private CustomUserDetails userDetails;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());

        mockMvc = MockMvcBuilders.standaloneSetup(moodDiaryController)
                .setCustomArgumentResolvers(TestPrincipals.resolver())
                .setControllerAdvice(new GlobalExceptionHandler(structuredLogger, handlerUtils, trustedProxyService, inputValidationUtil, null))
                .defaultResponseCharacterEncoding(java.nio.charset.StandardCharsets.UTF_8)
                .build();

        userDetails = TestPrincipals.signIn(TestPrincipals.principal(1L, "user@example.com", "sid-1"));
    }

    @AfterEach
    void signOut() {
        TestPrincipals.signOut();
    }

    @Test
    @DisplayName("마음 일기 생성 성공")
    void createMoodDiary_Success() throws Exception {
        MoodDiaryCreateRequest request = createTemplateRequest();
        MoodDiaryResponse response = new MoodDiaryResponse(
                10L,
                1L,
                request.diaryDate(),
                request.moodType(),
                request.diaryType(),
                request.templateAnswer1(),
                request.templateAnswer2(),
                request.templateAnswer3(),
                request.templateAnswer4(),
                null,
                LocalDateTime.now(),
                List.of()
        );

        when(moodDiaryService.createMoodDiary(eq(1L), any(MoodDiaryCreateRequest.class)))
                .thenReturn(response);

        mockMvc.perform(post("/mood-diary")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.moodDiaryId").value(10L))
                .andExpect(jsonPath("$.rewards").isArray());

        ArgumentCaptor<MoodDiaryCreateRequest> captor = ArgumentCaptor.forClass(MoodDiaryCreateRequest.class);
        verify(moodDiaryService).createMoodDiary(eq(1L), captor.capture());
        assertThat(captor.getValue().memberId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("인증 사용자와 요청 회원 ID 불일치 시 403")
    void createMoodDiary_ForbiddenWhenMemberMismatch() throws Exception {
        MoodDiaryCreateRequest request = new MoodDiaryCreateRequest(
                2L,
                LocalDate.of(2025, 12, 1),
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1", "A2", "A3", "A4",
                null
        );

        mockMvc.perform(post("/mood-diary")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(moodDiaryService);
    }

    @Test
    @DisplayName("생성: memberId 를 생략해도 토큰 회원으로 만든다")
    void createMoodDiary_WithoutMemberId_UsesPrincipal() throws Exception {
        String body = """
                {"diaryDate": "2026-11-29", "moodType": "HAPPY", "diaryType": "MOOD_ONLY"}
                """;
        when(moodDiaryService.createMoodDiary(eq(1L), any(MoodDiaryCreateRequest.class)))
                .thenReturn(diaryResponse(11L, LocalDate.of(2026, 11, 29)));

        mockMvc.perform(post("/mood-diary")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.moodDiaryId").value(11L));
    }

    @Test
    @DisplayName("인증 주체가 없으면 401")
    void createMoodDiary_Unauthenticated() throws Exception {
        TestPrincipals.signOut();

        mockMvc.perform(post("/mood-diary")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createTemplateRequest())))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(moodDiaryService);
    }

    @Test
    @DisplayName("새 경로: 목록·날짜·통계·캘린더는 토큰 회원으로 조회한다")
    void principalPaths_UseCurrentMember() throws Exception {
        LocalDate date = LocalDate.of(2026, 11, 29);
        when(moodDiaryService.getMoodDiariesByMember(1L, 0, 20))
                .thenReturn(new MoodDiaryListResponse(List.of(), 0, 0, 20, false, false));
        when(moodDiaryService.getMoodDiaryByDate(1L, date)).thenReturn(diaryResponse(7L, date));
        when(moodDiaryStatsService.getStats(1L, date.minusDays(6), date)).thenReturn(null);
        when(moodDiaryStatsService.getCalendar(1L, 2026, 11)).thenReturn(null);

        mockMvc.perform(get("/mood-diary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pageSize").value(20));
        mockMvc.perform(get("/mood-diary/date/{diary-date}", "2026-11-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moodDiaryId").value(7L));
        mockMvc.perform(get("/mood-diary/stats")
                        .param("startDate", "2026-11-23")
                        .param("endDate", "2026-11-29"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/mood-diary/calendar").param("year", "2026").param("month", "11"))
                .andExpect(status().isOk());

        verify(moodDiaryService).getMoodDiariesByMember(1L, 0, 20);
        verify(moodDiaryService).getMoodDiaryByDate(1L, date);
        verify(moodDiaryStatsService).getStats(1L, date.minusDays(6), date);
        verify(moodDiaryStatsService).getCalendar(1L, 2026, 11);
    }

    @Test
    @DisplayName("날짜 경로: 날짜 모양이 아니면 새 경로·옛 경로 모두 아니다 (404), 잘못된 날짜는 400")
    void dateRouting_DistinguishesDateFromMemberId() throws Exception {
        mockMvc.perform(get("/mood-diary/date/{x}", "abc"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/mood-diary/date/{x}", "2026-13-40"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(moodDiaryService);
    }

    @Test
    @DisplayName("마음 일기 단건 조회 성공")
    void getMoodDiary_Success() throws Exception {
        MoodDiaryResponse response = new MoodDiaryResponse(
                5L,
                1L,
                LocalDate.of(2025, 12, 1),
                null,
                null,
                null, null, null, null,
                null,
                null,
                null
        );

        when(moodDiaryService.getMoodDiary(5L, 1L)).thenReturn(response);

        mockMvc.perform(get("/mood-diary/{mood-diary-id}", 5L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moodDiaryId").value(5L))
                // 조회 응답에는 보상 필드가 없다 (생성 응답에만)
                .andExpect(jsonPath("$.rewards").doesNotExist());
    }

    @Test
    @DisplayName("마음 일기 단건 조회 실패")
    void getMoodDiary_NotFound() throws Exception {
        when(moodDiaryService.getMoodDiary(5L, 1L)).thenThrow(new CustomException(ErrorCode.MOOD_DIARY_NOT_FOUND) {});

        mockMvc.perform(get("/mood-diary/{mood-diary-id}", 5L))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("회원 일기 목록 조회 - 페이지 크기 제한 확인")
    void getMoodDiariesByMember_SizeCapped() throws Exception {
        MoodDiaryListResponse response = new MoodDiaryListResponse(
                List.of(),
                0,
                0,
                100,
                false,
                false
        );

        when(moodDiaryService.getMoodDiariesByMember(1L, 0, 200)).thenReturn(response);

        mockMvc.perform(get("/mood-diary/list/{member-id}", 1L)
                        .param("page", "0")
                        .param("size", "200"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pageSize").value(100));
    }

    @Test
    @DisplayName("특정 날짜 일기 조회 성공")
    void getMoodDiaryByDate_Success() throws Exception {
        LocalDate date = LocalDate.of(2025, 12, 3);
        MoodDiaryResponse response = new MoodDiaryResponse(
                7L,
                1L,
                date,
                null,
                null,
                null, null, null, null,
                null,
                null,
                null
        );

        when(moodDiaryService.getMoodDiaryByDate(1L, date)).thenReturn(response);

        mockMvc.perform(get("/mood-diary/date/{member-id}", 1L)
                        .param("diaryDate", date.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moodDiaryId").value(7L));
    }

    @Test
    @DisplayName("마음 일기 삭제 성공")
    void deleteMoodDiary_Success() throws Exception {
        doNothing().when(moodDiaryService).deleteMoodDiary(9L, 1L);

        mockMvc.perform(delete("/mood-diary/{mood-diary-id}", 9L))
                .andExpect(status().isNoContent());

        verify(moodDiaryService).deleteMoodDiary(9L, 1L);
    }

    @Test
    @DisplayName("마음 일기 삭제 권한 실패")
    void deleteMoodDiary_Forbidden() {
        doThrow(new CustomException(ErrorCode.FORBIDDEN) {})
                .when(moodDiaryService).deleteMoodDiary(5L, 1L);

        assertThatThrownBy(() -> moodDiaryController.deleteMoodDiary(5L, 1L))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private static MoodDiaryResponse diaryResponse(Long id, LocalDate date) {
        return new MoodDiaryResponse(id, 1L, date, MoodType.HAPPY, DiaryType.MOOD_ONLY,
                null, null, null, null, null, LocalDateTime.now(), null);
    }

    private MoodDiaryCreateRequest createTemplateRequest() {
        return new MoodDiaryCreateRequest(
                1L,
                LocalDate.of(2025, 12, 1),
                MoodType.HAPPY,
                DiaryType.TEMPLATE,
                "A1", "A2", "A3", "A4",
                null
        );
    }
}
