package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.Hamalog.controller.medication.MedicationScheduleGroupController;
import com.Hamalog.logging.LoggingConstants;
import com.Hamalog.logging.RequestLoggingFilter;
import com.Hamalog.logging.StructuredLogger;
import com.Hamalog.security.jwt.JwtTokenProvider;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 2026-11 보안 점검의 작은 항목들 E2E: access token 의 memberId 클레임, 클라이언트 추적 ID, 로그의 자유 텍스트
 */
@DisplayName("E2E: 보안 점검 후속 (토큰 memberId · 추적 ID · 로그 마스킹)")
class SecurityHardeningE2ETest extends BaseE2ETest {

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Nested
    @DisplayName("access token 의 memberId 클레임")
    class MemberIdClaim {

        @Test
        @DisplayName("subject(로그인 ID) 의 회원과 memberId 가 다르면 401 — 같은 sid·서명이어도")
        void mismatchedMemberIdIsRejected() throws Exception {
            loginAsTestMember();
            String sid = jwtTokenProvider.getSessionIdFromToken(accessToken);
            String forged = jwtTokenProvider.createAccessToken(testLoginId, testMember.getMemberId() + 1000, sid);

            mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + forged))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.memberId").value(testMember.getMemberId()));
        }
    }

    @Nested
    @DisplayName("X-Correlation-Id · X-Request-Id")
    class CorrelationId {

        @Test
        @DisplayName("영문·숫자·하이픈 64자 이하(UUID 등)는 그대로 쓴다")
        void safeIdIsKept() throws Exception {
            String id = UUID.randomUUID().toString();

            MockHttpServletResponse response = mockMvc.perform(get("/auth/csrf-status")
                            .header(LoggingConstants.CORRELATION_ID_HEADER, id)
                            .header(RequestLoggingFilter.REQUEST_ID_HEADER, "app-req-42"))
                    .andReturn().getResponse();

            assertThat(response.getHeader(LoggingConstants.CORRELATION_ID_HEADER)).isEqualTo(id);
            assertThat(response.getHeader(RequestLoggingFilter.REQUEST_ID_HEADER)).isEqualTo("app-req-42");
            assertThat(objectMapper.readTree(response.getContentAsString()).get("traceId").asString()).isEqualTo(id);
        }

        @ParameterizedTest
        @ValueSource(strings = {"abc\r\n2026-11-30 INFO fake log line", "<script>", "a b", "한글추적",
                "0123456789012345678901234567890123456789012345678901234567890123456789"})
        @DisplayName("그 밖의 값(줄바꿈·공백·기호·비ASCII·64자 초과)은 버리고 새 UUID — 로그·응답·traceId 에 끼워 넣지 못한다")
        void unsafeIdIsReplaced(String unsafe) throws Exception {
            MockHttpServletResponse response = mockMvc.perform(get("/auth/csrf-status")
                            .header(LoggingConstants.CORRELATION_ID_HEADER, unsafe)
                            .header(RequestLoggingFilter.REQUEST_ID_HEADER, unsafe))
                    .andReturn().getResponse();

            String correlationId = response.getHeader(LoggingConstants.CORRELATION_ID_HEADER);
            assertThat(correlationId).isNotEqualTo(unsafe);
            assertThat(UUID.fromString(correlationId)).isNotNull();
            assertThat(UUID.fromString(response.getHeader(RequestLoggingFilter.REQUEST_ID_HEADER))).isNotNull();
            assertThat(objectMapper.readTree(response.getContentAsString()).get("traceId").asString())
                    .isEqualTo(correlationId);
        }
    }

    @Nested
    @DisplayName("로그 마스킹")
    class LogMasking {

        @Test
        @DisplayName("복약 그룹 생성 로그에 그룹 이름 원문을 남기지 않는다 (글자 수만)")
        void groupNameIsMasked() throws Exception {
            loginAsTestMember();
            Logger logger = (Logger) LoggerFactory.getLogger(MedicationScheduleGroupController.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                mockMvc.perform(post("/medication-group").header("Authorization", bearerToken())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"우울증약그룹\",\"color\":\"BLUE\"}"))
                        .andExpect(status().isCreated());
            } finally {
                logger.detachAppender(appender);
            }

            assertThat(appender.list).isNotEmpty();
            assertThat(appender.list).allSatisfy(event ->
                    assertThat(event.getFormattedMessage()).doesNotContain("우울증약그룹"));
            assertThat(appender.list).anySatisfy(event ->
                    assertThat(event.getFormattedMessage()).contains("***(6자)"));
        }

        @Test
        @DisplayName("요청 로그의 user_id 는 인증된 회원의 memberId (예전엔 보안 필터보다 앞이라 늘 anonymous), 로그인 ID(이메일)는 남기지 않는다")
        void apiLogCarriesMemberIdNotLoginId() throws Exception {
            loginAsTestMember();
            Logger logger = (Logger) LoggerFactory.getLogger(StructuredLogger.class);
            Level previous = logger.getLevel();
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            logger.setLevel(Level.INFO);
            try {
                mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                        .andExpect(status().isOk());
                mockMvc.perform(get("/member/profile")).andExpect(status().isUnauthorized());
            } finally {
                logger.detachAppender(appender);
                logger.setLevel(previous);
            }

            assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(line -> assertThat(line).contains("status=200")
                            .contains("user_id=memberId:" + testMember.getMemberId()))
                    .anySatisfy(line -> assertThat(line).contains("status=401").contains("user_id=anonymous"))
                    .allSatisfy(line -> assertThat(line).doesNotContain(testMember.getLoginId()));
        }
    }
}
