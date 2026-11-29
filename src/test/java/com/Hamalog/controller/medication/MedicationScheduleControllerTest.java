package com.Hamalog.controller.medication;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.dto.medication.request.MedicationScheduleCreateRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleUpdateRequest;
import com.Hamalog.service.medication.MedicationScheduleService;
import com.Hamalog.support.TestPrincipals;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

@ExtendWith(MockitoExtension.class)
@TestPropertySource(locations = "classpath:application-test.properties")
@DisplayName("Medication Schedule Controller Tests")
class MedicationScheduleControllerTest {

    private MockMvc mockMvc;

    @Mock
    private MedicationScheduleService medicationScheduleService;

    @Mock
    private com.Hamalog.service.medication.FileStorageService fileStorageService;

    /** 그룹 정보 조회 (기본: 그룹 없음 — 빈 map·null) */
    @Mock
    private com.Hamalog.service.medication.MedicationScheduleGroupService medicationScheduleGroupService;

    @InjectMocks
    private MedicationScheduleController medicationScheduleController;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(medicationScheduleController)
                .setCustomArgumentResolvers(TestPrincipals.resolver(), new MockPageableArgumentResolver())
                .setHandlerExceptionResolvers(new SimpleExceptionResolver())
                .build();
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules(); // Register JavaTimeModule for LocalDateTime
        TestPrincipals.signIn(1L);
    }

    @AfterEach
    void signOut() {
        TestPrincipals.signOut();
    }

    /**
     * Custom argument resolver for Pageable parameters
     */
    private static class MockPageableArgumentResolver implements HandlerMethodArgumentResolver {

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return Pageable.class.isAssignableFrom(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                    NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            String page = webRequest.getParameter("page");
            String size = webRequest.getParameter("size");
            
            int pageNumber = page != null ? Integer.parseInt(page) : 0;
            int pageSize = size != null ? Integer.parseInt(size) : 20;
            
            return PageRequest.of(pageNumber, pageSize);
        }
    }

    /**
     * Simple exception resolver for handling service exceptions
     */
    private static class SimpleExceptionResolver implements HandlerExceptionResolver {

        @Override
        public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                           Object handler, Exception ex) {
            if (ex.getClass().getSimpleName().contains("MethodArgumentNotValid") ||
                ex.getClass().getSimpleName().contains("TypeMismatch") ||
                ex.getClass().getSimpleName().contains("HttpMessageNotReadable") ||
                ex.getClass().getSimpleName().contains("MissingServletRequest") ||
                ex.getClass().getSimpleName().contains("ConstraintViolation")) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return new ModelAndView();
            }
            else if (ex instanceof RuntimeException) {
                response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                return new ModelAndView();
            }
            return null;
        }
    }

    @Test
    @DisplayName("Should get medication schedules by member ID successfully")
    void getMedicationSchedules_ValidMemberId_ShouldReturnScheduleList() throws Exception {
        // given
        Long memberId = 1L;
        Pageable pageable = PageRequest.of(0, 10);

        MedicationSchedule schedule1 = createTestMedicationSchedule(1L);
        MedicationSchedule schedule2 = createTestMedicationSchedule(2L);
        List<MedicationSchedule> schedules = Arrays.asList(schedule1, schedule2);
        Page<MedicationSchedule> schedulePage = new PageImpl<>(schedules, pageable, schedules.size());

        when(medicationScheduleService.getMedicationSchedules(eq(memberId), any(Pageable.class)))
                .thenReturn(schedulePage);

        // when & then
        mockMvc.perform(get("/medication-schedule/list/{member-id}", memberId)
                .param("page", "0")
                .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.schedules.length()").value(2))
                .andExpect(jsonPath("$.schedules[0].medicationScheduleId").value(1L))
                .andExpect(jsonPath("$.schedules[1].medicationScheduleId").value(2L))
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.currentPage").value(0))
                .andExpect(jsonPath("$.pageSize").value(10));

        verify(medicationScheduleService).getMedicationSchedules(eq(memberId), any(Pageable.class));
    }

    @Test
    @DisplayName("Should return empty list when no medication schedules found")
    void getMedicationSchedules_NoSchedules_ShouldReturnEmptyList() throws Exception {
        // given
        Long memberId = 1L;
        Page<MedicationSchedule> emptyPage = new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 10), 0);

        when(medicationScheduleService.getMedicationSchedules(eq(memberId), any(Pageable.class)))
                .thenReturn(emptyPage);

        // when & then
        mockMvc.perform(get("/medication-schedule/list/{member-id}", memberId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules.length()").value(0))
                .andExpect(jsonPath("$.totalCount").value(0));

        verify(medicationScheduleService).getMedicationSchedules(eq(memberId), any(Pageable.class));
    }

    @Test
    @DisplayName("새 경로 GET /medication-schedule: 토큰 회원의 목록, active 생략 = 전체")
    void getMyMedicationSchedules_UsesPrincipal() throws Exception {
        // given
        MedicationSchedule schedule = createTestMedicationSchedule(1L);
        Page<MedicationSchedule> page = new PageImpl<>(List.of(schedule), PageRequest.of(0, 20), 1);
        when(medicationScheduleService.getMedicationSchedulesWithFilter(eq(1L), eq(null), any(Pageable.class)))
                .thenReturn(page);

        // when & then
        mockMvc.perform(get("/medication-schedule"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules.length()").value(1))
                .andExpect(jsonPath("$.schedules[0].medicationScheduleId").value(1L));

        verify(medicationScheduleService).getMedicationSchedulesWithFilter(eq(1L), eq(null), any(Pageable.class));
    }

    @Test
    @DisplayName("새 경로 GET /medication-schedule?active=false: 필터를 넘기고 페이지 크기는 100 으로 줄인다")
    void getMyMedicationSchedules_FilterAndPageCap() throws Exception {
        // given
        when(medicationScheduleService.getMedicationSchedulesWithFilter(eq(1L), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 100), 0));

        // when & then
        mockMvc.perform(get("/medication-schedule").param("active", "false").param("size", "500"))
                .andExpect(status().isOk());

        org.mockito.ArgumentCaptor<Pageable> captor = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(medicationScheduleService).getMedicationSchedulesWithFilter(eq(1L), eq(false), captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("새 경로 GET /medication-schedule/search?keyword=: 토큰 회원의 검색")
    void searchMyMedicationSchedules_UsesPrincipal() throws Exception {
        // given
        MedicationSchedule schedule = createTestMedicationSchedule(3L);
        when(medicationScheduleService.searchMedicationSchedules(eq(1L), eq("타이레놀"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(schedule), PageRequest.of(0, 20), 1));

        // when & then
        mockMvc.perform(get("/medication-schedule/search").param("keyword", "타이레놀"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules[0].medicationScheduleId").value(3L));
    }

    @Test
    @DisplayName("옛 경로 /search/{member-id}·/filter/{member-id} 도 같은 서비스를 부른다 (별칭)")
    void legacySearchAndFilterAliases() throws Exception {
        // given
        when(medicationScheduleService.searchMedicationSchedules(eq(1L), eq("비타민"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        when(medicationScheduleService.getMedicationSchedulesWithFilter(eq(1L), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        // when & then
        mockMvc.perform(get("/medication-schedule/search/{member-id}", 1L).param("keyword", "비타민"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/medication-schedule/filter/{member-id}", 1L).param("active", "true"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("등록: data.memberId 를 생략해도 토큰 회원으로 만든다")
    void createMedicationSchedule_WithoutMemberId_UsesPrincipal() throws Exception {
        // given
        MedicationScheduleCreateRequest request = new MedicationScheduleCreateRequest(
                null, "Test Medication", null, null, null, java.time.LocalDate.of(2026, 11, 29), 7, 2,
                com.Hamalog.domain.medication.AlarmType.SOUND);
        MedicationSchedule created = createTestMedicationSchedule(9L);
        when(medicationScheduleService.createMedicationSchedule(eq(1L), any(MedicationScheduleCreateRequest.class), any()))
                .thenReturn(created);

        // when & then
        mockMvc.perform(multipart("/medication-schedule")
                        .part(createJsonPart("data", objectMapper.writeValueAsString(request))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicationScheduleId").value(9L));
    }

    @Test
    @DisplayName("등록: data.memberId 가 토큰 회원과 다르면 서비스를 부르지 않는다 (403)")
    void createMedicationSchedule_OtherMemberId_Rejected() throws Exception {
        // given
        MedicationScheduleCreateRequest request = new MedicationScheduleCreateRequest(
                2L, "Test Medication", null, null, null, java.time.LocalDate.of(2026, 11, 29), 7, 2,
                com.Hamalog.domain.medication.AlarmType.SOUND);

        // when & then (이 테스트의 예외 리졸버는 CustomException 을 5xx 로 바꾼다 - 실제 403 은 E2E 에서 확인)
        mockMvc.perform(multipart("/medication-schedule")
                        .part(createJsonPart("data", objectMapper.writeValueAsString(request))))
                .andExpect(status().is5xxServerError());

        verifyNoInteractions(medicationScheduleService);
        verifyNoInteractions(fileStorageService);
    }

    @Test
    @DisplayName("Should get medication schedule by ID successfully")
    void getMedicationScheduleById_ValidId_ShouldReturnSchedule() throws Exception {
        // given
        Long scheduleId = 1L;
        MedicationSchedule schedule = createTestMedicationSchedule(scheduleId);

        when(medicationScheduleService.getMedicationSchedule(scheduleId)).thenReturn(schedule);

        // when & then
        mockMvc.perform(get("/medication-schedule/{medication-schedule-id}", scheduleId))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.medicationScheduleId").value(scheduleId))
                .andExpect(jsonPath("$.name").value("Test Medication"));

        verify(medicationScheduleService).getMedicationSchedule(scheduleId);
    }

    @Test
    @DisplayName("Should create medication schedule successfully without image")
    void createMedicationSchedule_ValidRequestWithoutImage_ShouldReturnCreatedSchedule() throws Exception {
        // given
        MedicationScheduleCreateRequest request = createTestCreateRequest();
        MedicationSchedule createdSchedule = createTestMedicationSchedule(1L);

        when(medicationScheduleService.createMedicationSchedule(eq(1L), any(MedicationScheduleCreateRequest.class), any()))
                .thenReturn(createdSchedule);

        // when & then
        mockMvc.perform(multipart("/medication-schedule")
                .part(createJsonPart("data", objectMapper.writeValueAsString(request))))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.medicationScheduleId").value(1L))
                .andExpect(jsonPath("$.name").value("Test Medication"));

        verify(medicationScheduleService).createMedicationSchedule(eq(1L), any(MedicationScheduleCreateRequest.class), any());
    }

    @Test
    @DisplayName("Should create medication schedule successfully with image")
    void createMedicationSchedule_ValidRequestWithImage_ShouldReturnCreatedSchedule() throws Exception {
        // given
        MedicationScheduleCreateRequest request = createTestCreateRequest();
        MedicationSchedule createdSchedule = createTestMedicationSchedule(1L);

        // Create a valid JPEG file header (Magic Number: FF D8 FF E0 ...)
        byte[] validJpegHeader = new byte[] {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, // JPEG magic number
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,     // JFIF header
            0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00      // Additional JPEG data
        };
        MockMultipartFile imageFile = new MockMultipartFile("image", "test.jpg", "image/jpeg", validJpegHeader);

        when(fileStorageService.save(any())).thenReturn("stored-image.jpg");
        when(medicationScheduleService.createMedicationSchedule(eq(1L), any(MedicationScheduleCreateRequest.class), any()))
                .thenReturn(createdSchedule);

        // when & then
        mockMvc.perform(multipart("/medication-schedule")
                .file(imageFile)
                .part(createJsonPart("data", objectMapper.writeValueAsString(request))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicationScheduleId").value(1L));

        // 업로드된 이미지는 저장 후 그 경로로 스케줄이 생성돼야 한다
        verify(fileStorageService).save(any());
        verify(medicationScheduleService).createMedicationSchedule(eq(1L), any(MedicationScheduleCreateRequest.class), eq("stored-image.jpg"));
    }

    @Test
    @DisplayName("사진 교체: 새 파일을 먼저 저장하고 DB 갱신이 실패하면 새 파일만 지운다 (이전 사진 파일은 건드리지 않음)")
    void updateScheduleImage_ServiceFails_KeepsOldFile() throws Exception {
        byte[] jpeg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46};
        MockMultipartFile imageFile = new MockMultipartFile("image", "new.jpg", "image/jpeg", jpeg);
        when(fileStorageService.save(any())).thenReturn("new-stored.jpg");
        when(medicationScheduleService.updateScheduleImage(1L, "new-stored.jpg"))
                .thenThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException(MedicationSchedule.class, 1L));

        mockMvc.perform(multipart(org.springframework.http.HttpMethod.PUT, "/medication-schedule/{id}/image", 1L)
                        .file(imageFile))
                .andExpect(status().is5xxServerError());

        org.mockito.InOrder order = inOrder(fileStorageService, medicationScheduleService);
        order.verify(fileStorageService).save(any());
        order.verify(medicationScheduleService).updateScheduleImage(1L, "new-stored.jpg");
        order.verify(fileStorageService).delete("new-stored.jpg");
        verify(fileStorageService, never()).delete(org.mockito.ArgumentMatchers.argThat(name -> !"new-stored.jpg".equals(name)));
        verify(medicationScheduleService, never()).getScheduleImagePath(any());
    }

    @Test
    @DisplayName("Should update medication schedule successfully")
    void updateMedicationSchedule_ValidRequest_ShouldReturnUpdatedSchedule() throws Exception {
        // given
        Long scheduleId = 1L;
        MedicationScheduleUpdateRequest request = createTestUpdateRequest();
        MedicationSchedule updatedSchedule = createTestMedicationSchedule(scheduleId);

        when(medicationScheduleService.updateMedicationSchedule(eq(scheduleId), any(MedicationScheduleUpdateRequest.class)))
                .thenReturn(updatedSchedule);

        // when & then
        mockMvc.perform(put("/medication-schedule/{medication-schedule-id}", scheduleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.medicationScheduleId").value(scheduleId));

        verify(medicationScheduleService).updateMedicationSchedule(eq(scheduleId), any(MedicationScheduleUpdateRequest.class));
    }

    @Test
    @DisplayName("Should delete medication schedule successfully")
    void deleteMedicationSchedule_ValidId_ShouldReturnNoContent() throws Exception {
        // given
        Long scheduleId = 1L;
        doNothing().when(medicationScheduleService).deleteMedicationSchedule(scheduleId);

        // when & then
        mockMvc.perform(delete("/medication-schedule/{medication-schedule-id}", scheduleId))
                .andExpect(status().isNoContent());

        verify(medicationScheduleService).deleteMedicationSchedule(scheduleId);
    }

    @Test
    @DisplayName("Should handle service exceptions properly")
    void getMedicationSchedule_ServiceException_ShouldReturnError() throws Exception {
        // given
        Long scheduleId = 1L;
        when(medicationScheduleService.getMedicationSchedule(scheduleId))
                .thenThrow(new RuntimeException("Schedule not found"));

        // when & then
        mockMvc.perform(get("/medication-schedule/{medication-schedule-id}", scheduleId))
                .andExpect(status().isInternalServerError());

        verify(medicationScheduleService).getMedicationSchedule(scheduleId);
    }

    @Test
    @DisplayName("Should return 400 for invalid path variable")
    void getMedicationSchedule_InvalidPathVariable_ShouldReturn400() throws Exception {
        // when & then
        mockMvc.perform(get("/medication-schedule/invalid"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(medicationScheduleService);
    }

    @Test
    @DisplayName("Should handle pagination parameters correctly")
    void getMedicationSchedules_WithPagination_ShouldPassCorrectParameters() throws Exception {
        // given
        Long memberId = 1L;
        Page<MedicationSchedule> emptyPage = new PageImpl<>(Collections.emptyList(), PageRequest.of(1, 5), 0);

        when(medicationScheduleService.getMedicationSchedules(eq(memberId), any(Pageable.class)))
                .thenReturn(emptyPage);

        // when & then
        mockMvc.perform(get("/medication-schedule/list/{member-id}", memberId)
                .param("page", "1")
                .param("size", "5")
                .param("sort", "medicationName,asc"))
                .andExpect(status().isOk());

        verify(medicationScheduleService).getMedicationSchedules(eq(memberId), any(Pageable.class));
    }

    @Test
    @DisplayName("Should return 400 for malformed JSON in update request")
    void updateMedicationSchedule_MalformedJson_ShouldReturn400() throws Exception {
        // given
        Long scheduleId = 1L;
        String malformedJson = "{\"invalid\": " + "json" + "}";

        // when & then
        mockMvc.perform(put("/medication-schedule/{medication-schedule-id}", scheduleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(malformedJson))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(medicationScheduleService);
    }

    @Test
    @DisplayName("Should handle multipart request without data part")
    void createMedicationSchedule_MissingDataPart_ShouldReturn400() throws Exception {
        // given
        MockMultipartFile imageFile = new MockMultipartFile("image", "test.jpg", "image/jpeg", "test image content".getBytes());

        // when & then
        mockMvc.perform(multipart("/medication-schedule")
                .file(imageFile))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(medicationScheduleService);
    }

    // Helper methods
    private MedicationSchedule createTestMedicationSchedule(Long scheduleId) {
        // Mock Member object
        com.Hamalog.domain.member.Member mockMember = mock(com.Hamalog.domain.member.Member.class);
        when(mockMember.getMemberId()).thenReturn(1L);

        // Mock MedicationSchedule
        MedicationSchedule mockSchedule = mock(MedicationSchedule.class);
        when(mockSchedule.getMedicationScheduleId()).thenReturn(scheduleId);
        when(mockSchedule.getMember()).thenReturn(mockMember);
        when(mockSchedule.getName()).thenReturn("Test Medication");
        when(mockSchedule.getHospitalName()).thenReturn("Test Hospital");
        when(mockSchedule.getPrescriptionDate()).thenReturn(java.time.LocalDate.now());
        when(mockSchedule.getMemo()).thenReturn("Test memo");
        when(mockSchedule.getStartOfAd()).thenReturn(java.time.LocalDate.now());
        when(mockSchedule.getPrescriptionDays()).thenReturn(7);
        when(mockSchedule.getPerDay()).thenReturn(2);
        when(mockSchedule.getAlarmType()).thenReturn(com.Hamalog.domain.medication.AlarmType.SOUND);
        return mockSchedule;
    }

    private MedicationScheduleCreateRequest createTestCreateRequest() {
        return new MedicationScheduleCreateRequest(
                1L, // memberId
                "Test Medication", // name
                "Test Hospital", // hospitalName
                java.time.LocalDate.of(2024, 1, 1), // prescriptionDate
                "Test memo", // memo
                java.time.LocalDate.of(2024, 1, 2), // startOfAd
                7, // prescriptionDays
                2, // perDay
                com.Hamalog.domain.medication.AlarmType.SOUND // alarmType
        );
    }

    private MedicationScheduleUpdateRequest createTestUpdateRequest() {
        return new MedicationScheduleUpdateRequest(
                "Updated Medication", // name
                "Updated Hospital", // hospitalName
                java.time.LocalDate.now(), // prescriptionDate
                "Updated memo", // memo
                java.time.LocalDate.now().plusDays(1), // startOfAd
                10, // prescriptionDays
                3, // perDay
                com.Hamalog.domain.medication.AlarmType.VIBE // alarmType
        );
    }

    private org.springframework.mock.web.MockPart createJsonPart(String name, String content) {
        org.springframework.mock.web.MockPart part = new org.springframework.mock.web.MockPart(name, content.getBytes());
        part.getHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
        return part;
    }
}