package com.Hamalog.controller.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.common.time.AppClock;
import com.Hamalog.common.time.ShiftableClock;
import com.Hamalog.config.TestRedisConfig;
import com.Hamalog.domain.medication.DosePolicy;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.auth.MemberConsentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로컬 개발 시계 ({@code /dev/clock}) — local 프로필 컨텍스트 (dev-up.sh 로 띄우는 서버와 같은 설정, Redis 만 가짜)
 *
 * <p>시계를 옮기면 업무 시각(논리적 날짜·엔티티 기록 시각)은 따라가고, 인프라 시각(JWT 만료)은 실제 시각 그대로인지 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(TestRedisConfig.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("로컬 개발 시계 /dev/clock (local 프로필)")
class DevClockLocalProfileTest {

    private static final String PASSWORD = "Test1234!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MemberConsentService memberConsentService;

    @Autowired
    private ShiftableClock shiftableClock;

    @Autowired
    private Clock clock;

    private String accessToken;

    @BeforeEach
    void setUp() throws Exception {
        shiftableClock.reset();
        accessToken = loginAsNewMember();
    }

    @AfterEach
    void tearDown() {
        shiftableClock.reset();
    }

    /** 약관에 동의한 새 회원으로 로그인 → access token (실제 시각에 발급) */
    private String loginAsNewMember() throws Exception {
        String loginId = "clock" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        Member member = memberRepository.save(Member.builder()
                .loginId(loginId)
                .password(passwordEncoder.encode(PASSWORD))
                .name("시계")
                .nickName("시계" + loginId.substring(5, 9))
                .phoneNumber("010" + String.format("%08d", Math.abs(loginId.hashCode()) % 100000000))
                .birth(LocalDate.of(1990, 1, 1))
                .createdAt(LocalDateTime.now(clock))
                .build());
        memberConsentService.recordConsent(member, TermsAgreementFixtures.requiredOnly());

        String body = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + loginId + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("access_token").asText();
    }

    private ResultActions putClock(String json) throws Exception {
        return mockMvc.perform(put("/dev/clock")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private JsonNode getJson(String url) throws Exception {
        String body = mockMvc.perform(get(url).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    @Test
    @DisplayName("local 프로필의 앱 Clock 은 옮길 수 있는 시계이고, 엔티티용 AppClock 도 같은 시계다")
    void appClockIsShiftable() {
        assertThat(clock).isSameAs(shiftableClock);
        assertThat(AppClock.clock()).isSameAs(shiftableClock);
    }

    @Nested
    @DisplayName("04:00 경계")
    class LogicalDayBoundary {

        @Test
        @DisplayName("03:59:30 → 04:00 으로 옮기면 GET /medication-doses·GET /hama 의 논리적 날짜가 다음 날로 바뀐다")
        void logicalDateFollowsShiftedClock() throws Exception {
            // given: 12-01 03:59:30 (아직 11-30 의 논리적 하루). 시계는 계속 흐르지만 30초 안에 끝난다
            putClock("{\"at\":\"2026-12-01T03:59:30\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logicalDate").value("2026-11-30"))
                    .andExpect(jsonPath("$.fixed").value(false));

            assertThat(getJson("/medication-doses").get("date").asText()).isEqualTo("2026-11-30");
            assertThat(getJson("/hama").get("today").asText()).isEqualTo("2026-11-30");

            // when: 04:00
            putClock("{\"at\":\"2026-12-01T04:00:00\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logicalDate").value("2026-12-01"));

            // then
            assertThat(getJson("/medication-doses").get("date").asText()).isEqualTo("2026-12-01");
            assertThat(getJson("/hama").get("today").asText()).isEqualTo("2026-12-01");
        }

        @Test
        @DisplayName("fixed=true 면 그 시각에서 멈춘다 (03:59:59 에 멈추면 계속 11-30)")
        void fixedClockStops() throws Exception {
            putClock("{\"at\":\"2026-12-01T03:59:59\",\"fixed\":true}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.now").value("2026-12-01T03:59:59"))
                    .andExpect(jsonPath("$.fixed").value(true));

            Thread.sleep(1100);

            JsonNode clockState = getJson("/dev/clock");
            assertThat(clockState.get("now").asText()).isEqualTo("2026-12-01T03:59:59");
            assertThat(clockState.get("logicalDate").asText()).isEqualTo("2026-11-30");
            assertThat(getJson("/medication-doses").get("date").asText()).isEqualTo("2026-11-30");
        }
    }

    @Nested
    @DisplayName("업무 시각 vs 인프라 시각")
    class BusinessVsInfra {

        @Test
        @DisplayName("하루 뒤로 옮기기 전에 발급한 JWT 는 그대로 통한다 (토큰 만료는 실제 시각)")
        void jwtIssuedBeforeShiftStillAccepted() throws Exception {
            // given: 로그인(setUp) 뒤 +1일
            putClock("{\"offsetSeconds\":86400}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.offsetSeconds").value(86400))
                    .andExpect(jsonPath("$.fixed").value(false));

            // when & then: 같은 토큰으로 업무 API 가 200, 날짜는 하루 뒤의 논리적 날짜
            LocalDate expected = DosePolicy.logicalDateOf(LocalDateTime.now().plusDays(1));
            assertThat(getJson("/medication-doses").get("date").asText()).isEqualTo(expected.toString());
            // 세션 목록(세션 만료 = 실제 시각)에도 그대로 살아 있다
            assertThat(getJson("/auth/sessions").get("totalActiveSessions").asInt()).isEqualTo(1);
        }

        @Test
        @DisplayName("엔티티가 찍는 기록 시각(@PrePersist)도 옮긴 시각을 따른다")
        void entityTimestampsFollowShiftedClock() throws Exception {
            putClock("{\"at\":\"2027-01-15T10:00:00\",\"fixed\":true}").andExpect(status().isOk());

            mockMvc.perform(post("/mood-diary")
                            .header("Authorization", "Bearer " + accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"diaryDate\":\"2027-01-15\",\"moodType\":\"HAPPY\",\"diaryType\":\"MOOD_ONLY\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.createdAt").value("2027-01-15T10:00:00"));
        }
    }

    @Nested
    @DisplayName("조회·되돌리기·검증")
    class ReadResetValidate {

        @Test
        @DisplayName("처음엔 실제 시각 (offset 0), DELETE 하면 실제 시각으로 돌아간다")
        void resetToRealTime() throws Exception {
            JsonNode initial = getJson("/dev/clock");
            assertThat(initial.get("offsetSeconds").asLong()).isZero();
            assertThat(initial.get("fixed").asBoolean()).isFalse();

            putClock("{\"offsetSeconds\":-604800}").andExpect(status().isOk());
            assertThat(getJson("/dev/clock").get("offsetSeconds").asLong()).isEqualTo(-604800);

            mockMvc.perform(delete("/dev/clock").header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.offsetSeconds").value(0))
                    .andExpect(jsonPath("$.fixed").value(false));
            LocalDateTime now = LocalDateTime.parse(getJson("/dev/clock").get("now").asText());
            assertThat(Duration.between(now, LocalDateTime.now()).abs()).isLessThan(Duration.ofSeconds(5));
        }

        @Test
        @DisplayName("바꿀 때마다 WARN 로그를 남긴다")
        void logsWarnOnChange(CapturedOutput output) throws Exception {
            putClock("{\"offsetSeconds\":3600}").andExpect(status().isOk());
            mockMvc.perform(delete("/dev/clock").header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk());

            assertThat(output.getOut()).contains("[DEV_CLOCK] 앱 시계 변경").contains("[DEV_CLOCK] 앱 시계를 실제 시각으로 되돌림");
        }

        @Test
        @DisplayName("offsetSeconds 와 at 을 둘 다 보내거나 둘 다 빼면 400, 범위를 넘으면 400")
        void validation() throws Exception {
            putClock("{\"offsetSeconds\":60,\"at\":\"2026-12-01T04:00:00\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
            putClock("{}").andExpect(status().isBadRequest());
            putClock("{\"fixed\":true}").andExpect(status().isBadRequest());
            putClock("{\"offsetSeconds\":999999999999}").andExpect(status().isBadRequest());
            putClock("{\"at\":\"1999-12-31T23:59:59\"}").andExpect(status().isBadRequest());

            assertThat(shiftableClock.offset()).isZero();
        }

        @Test
        @DisplayName("로그인하지 않으면 401 (같은 망에 열려 있지 않다)")
        void requiresAuthentication() throws Exception {
            mockMvc.perform(get("/dev/clock")).andExpect(status().isUnauthorized());
            mockMvc.perform(put("/dev/clock").contentType(MediaType.APPLICATION_JSON).content("{\"offsetSeconds\":60}"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(delete("/dev/clock")).andExpect(status().isUnauthorized());

            assertThat(shiftableClock.offset()).isZero();
        }
    }
}
