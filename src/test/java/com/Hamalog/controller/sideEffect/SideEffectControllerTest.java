package com.Hamalog.controller.sideEffect;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.sideEffect.SideEffectCategory;
import com.Hamalog.dto.sideEffect.request.CustomSideEffectCreateRequest;
import com.Hamalog.dto.sideEffect.request.SideEffectRecordRequest;
import com.Hamalog.dto.sideEffect.response.CustomSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.RecentSideEffectResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectCatalogResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectItemResponse;
import com.Hamalog.dto.sideEffect.response.SideEffectRecordResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.sideEffect.SideEffectNotFoundException;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.service.sideEffect.RecentSideEffectService;
import com.Hamalog.service.sideEffect.SideEffectCatalogService;
import com.Hamalog.service.sideEffect.SideEffectService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

@ExtendWith(MockitoExtension.class)
@DisplayName("증상 컨트롤러 테스트")
class SideEffectControllerTest {

    private static final long MEMBER_ID = 1L;

    private MockMvc mockMvc;

    @Mock
    private SideEffectService sideEffectService;

    @Mock
    private SideEffectCatalogService sideEffectCatalogService;

    @Mock
    private RecentSideEffectService recentSideEffectService;

    @InjectMocks
    private SideEffectController sideEffectController;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(sideEffectController)
                .setCustomArgumentResolvers(new PrincipalResolver())
                .setHandlerExceptionResolvers(new SimpleExceptionResolver())
                .build();
    }

    /** @AuthenticationPrincipal CustomUserDetails 에 회원 1 을 넣는다 */
    private static class PrincipalResolver implements HandlerMethodArgumentResolver {
        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            Member member = Member.builder()
                    .loginId("me@hamalog.com").password("pw").name("나").nickName("나")
                    .phoneNumber("01000000000").birth(LocalDate.of(1990, 1, 1)).createdAt(LocalDateTime.now())
                    .build();
            ReflectionTestUtils.setField(member, "memberId", MEMBER_ID);
            return new CustomUserDetails(member);
        }
    }

    /** 운영 GlobalExceptionHandler 와 같은 상태 코드만 흉내 낸다 */
    private static class SimpleExceptionResolver implements HandlerExceptionResolver {
        @Override
        public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                             Object handler, Exception ex) {
            if (ex instanceof CustomException custom) {
                int status = switch (custom.getErrorCode()) {
                    case FORBIDDEN -> 403;
                    case SIDE_EFFECT_NOT_FOUND -> 404;
                    default -> 400;
                };
                response.setStatus(status);
            } else {
                response.setStatus(400);
            }
            return new ModelAndView();
        }
    }

    private static SideEffectItemResponse item(long id, String code, String name, SideEffectCategory category, int order) {
        return new SideEffectItemResponse(id, code, name, category, order, false);
    }

    @Nested
    @DisplayName("GET /side-effect/catalog")
    class Catalog {

        @Test
        @DisplayName("성공: 토큰 회원 기준으로 그룹·내 증상을 돌려준다")
        void success() throws Exception {
            // given
            SideEffectCatalogResponse response = new SideEffectCatalogResponse(
                    List.of(new SideEffectCatalogResponse.SideEffectGroupResponse(
                            SideEffectCategory.PHYSICAL, "신체", "신체 증상",
                            List.of(item(9L, "HEADACHE", "두통", SideEffectCategory.PHYSICAL, 9)))),
                    List.of(new SideEffectItemResponse(41L, null, "충동 조절 안됨", null, 0, true)));
            when(sideEffectCatalogService.getCatalog(MEMBER_ID)).thenReturn(response);

            // when & then
            mockMvc.perform(get("/side-effect/catalog"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.groups[0].group").value("PHYSICAL"))
                    .andExpect(jsonPath("$.groups[0].tabLabel").value("신체"))
                    .andExpect(jsonPath("$.groups[0].sectionTitle").value("신체 증상"))
                    .andExpect(jsonPath("$.groups[0].items[0].code").value("HEADACHE"))
                    .andExpect(jsonPath("$.groups[0].items[0].isCustom").value(false))
                    .andExpect(jsonPath("$.customItems[0].isCustom").value(true));
        }
    }

    @Nested
    @DisplayName("POST /side-effect/custom")
    class Custom {

        @Test
        @DisplayName("성공: 새로 만들면 201")
        void success_created() throws Exception {
            when(sideEffectCatalogService.createCustomSideEffect(eq(MEMBER_ID), any(CustomSideEffectCreateRequest.class)))
                    .thenReturn(new CustomSideEffectResponse(41L, null, "충동 조절 안됨", null, 0, true, true));

            mockMvc.perform(post("/side-effect/custom")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"충동 조절 안됨\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.sideEffectId").value(41))
                    .andExpect(jsonPath("$.created").value(true))
                    .andExpect(jsonPath("$.isCustom").value(true));
        }

        @Test
        @DisplayName("성공: 같은 이름이 이미 있으면 200")
        void success_existing() throws Exception {
            when(sideEffectCatalogService.createCustomSideEffect(eq(MEMBER_ID), any(CustomSideEffectCreateRequest.class)))
                    .thenReturn(new CustomSideEffectResponse(13L, "DRY_MOUTH", "입 마름", SideEffectCategory.PHYSICAL,
                            13, false, false));

            mockMvc.perform(post("/side-effect/custom")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"입마름\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("DRY_MOUTH"))
                    .andExpect(jsonPath("$.created").value(false));
        }

        @Test
        @DisplayName("실패: 이름이 비었거나 20자 초과면 400")
        void fail_invalidName() throws Exception {
            mockMvc.perform(post("/side-effect/custom")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"  \"}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(post("/side-effect/custom")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + "가".repeat(21) + "\"}"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(sideEffectCatalogService);
        }
    }

    @Nested
    @DisplayName("GET /side-effect/recent")
    class Recent {

        @Test
        @DisplayName("성공: userId 없이 토큰 회원 기준 배열을 돌려준다")
        void success_withoutUserId() throws Exception {
            when(recentSideEffectService.getRecentSideEffects(MEMBER_ID)).thenReturn(List.of(
                    new RecentSideEffectResponse(9L, "HEADACHE", "두통", SideEffectCategory.PHYSICAL, false,
                            LocalDateTime.of(2026, 11, 29, 9, 10))));

            mockMvc.perform(get("/side-effect/recent"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].sideEffectId").value(9))
                    .andExpect(jsonPath("$[0].isCustom").value(false))
                    .andExpect(jsonPath("$[0].lastUsedAt").exists());
        }

        @Test
        @DisplayName("성공: 예전 클라이언트가 자기 userId 를 보내도 동작한다")
        void success_withOwnUserId() throws Exception {
            when(recentSideEffectService.getRecentSideEffects(MEMBER_ID)).thenReturn(List.of());

            mockMvc.perform(get("/side-effect/recent").param("userId", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isArray());
        }

        @Test
        @DisplayName("실패: 다른 회원 userId 는 403")
        void fail_otherUserId() throws Exception {
            mockMvc.perform(get("/side-effect/recent").param("userId", "2"))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(recentSideEffectService);
        }
    }

    @Nested
    @DisplayName("DELETE /side-effect/recent/{side-effect-id}")
    class HideRecent {

        @Test
        @DisplayName("성공: 204")
        void success() throws Exception {
            mockMvc.perform(delete("/side-effect/recent/{id}", 9L))
                    .andExpect(status().isNoContent());
            verify(recentSideEffectService).hideFromRecent(MEMBER_ID, 9L);
        }

        @Test
        @DisplayName("실패: 다른 회원 증상이면 404")
        void fail_notAccessible() throws Exception {
            org.mockito.Mockito.doThrow(new SideEffectNotFoundException())
                    .when(recentSideEffectService).hideFromRecent(MEMBER_ID, 42L);

            mockMvc.perform(delete("/side-effect/recent/{id}", 42L))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("POST /side-effect/record")
    class CreateRecord {

        @Test
        @DisplayName("성공: memberId·createdAt 없이 201 + 기록 본문")
        void success() throws Exception {
            when(sideEffectService.createSideEffectRecord(eq(MEMBER_ID), any(SideEffectRecordRequest.class)))
                    .thenReturn(new SideEffectRecordResponse(100L, MEMBER_ID, LocalDateTime.of(2026, 11, 29, 9, 10),
                            List.of(new SideEffectRecordResponse.SideEffectDetailResponse(9L, "두통", 3, "HEADACHE", false))));

            mockMvc.perform(post("/side-effect/record")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sideEffects\":[{\"sideEffectId\":9,\"degree\":3}]}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.sideEffectRecordId").value(100))
                    .andExpect(jsonPath("$.sideEffects[0].degree").value(3))
                    .andExpect(jsonPath("$.sideEffects[0].isCustom").value(false));
        }

        @Test
        @DisplayName("실패: 심각도 4 는 400 (1-3 만 허용)")
        void fail_degreeOutOfRange() throws Exception {
            mockMvc.perform(post("/side-effect/record")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sideEffects\":[{\"sideEffectId\":9,\"degree\":4}]}"))
                    .andExpect(status().isBadRequest());
            verify(sideEffectService, never()).createSideEffectRecord(any(), any());
        }

        @Test
        @DisplayName("실패: 빈 목록·본문 없음은 400")
        void fail_emptyOrMissingBody() throws Exception {
            mockMvc.perform(post("/side-effect/record")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sideEffects\":[]}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(post("/side-effect/record").contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("실패: 서비스에서 중복 증상 → 400")
        void fail_duplicate() throws Exception {
            when(sideEffectService.createSideEffectRecord(eq(MEMBER_ID), any(SideEffectRecordRequest.class)))
                    .thenThrow(new CustomException(ErrorCode.DUPLICATE_SIDE_EFFECT_IN_RECORD));

            mockMvc.perform(post("/side-effect/record")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sideEffects\":[{\"sideEffectId\":9,\"degree\":1},{\"sideEffectId\":9,\"degree\":2}]}"))
                    .andExpect(status().isBadRequest());
        }
    }
}
