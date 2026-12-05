package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.config.TestRedisConfig;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.request.LoginRequest;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.service.auth.MemberConsentService;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * E2E 통합 테스트 기반 클래스
 *
 * 실제 애플리케이션 컨텍스트를 로드하여 전체 플로우를 테스트합니다.
 * - 실제 DB (H2 in-memory)
 * - Mock Redis
 * - 실제 Spring Security 필터 체인
 * - Clock 을 주입받는 서비스는 TestClockConfig.NOW 로 고정된 시각 사용
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import({TestRedisConfig.class, TestClockConfig.class})
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.flyway.enabled=false",
    "logging.level.org.hibernate.SQL=warn",
    "hamalog.encryption.key=+ZFRGoRl5CElrJfikdx1TmzQ3U8OJ+J6im5OMjuvsqE=",
    "jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi1tdXN0LWJlLWF0LWxlYXN0LTI1Ni1iaXRz",
    "jwt.access-token-validity=3600000",
    "jwt.refresh-token-validity=86400000",
    "app.security.csrf.enabled=false"
})
// 테스트를 트랜잭션으로 감싸지 않는다 - 운영처럼 요청마다 서비스 트랜잭션만 열린다 (open-in-view=false).
// 예전에는 클래스 전체가 테스트 트랜잭션 안이라 요청 밖의 지연 로딩·트랜잭션 경계 오류를 못 잡았다 (테스트 기반 M7).
// 테스트 사이 격리는 테스트마다 다른 회원(무작위 로그인 ID)으로 한다. 저장소를 직접 쓰는 준비 작업은 inTransaction 으로.
@Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
public abstract class BaseE2ETest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected MemberRepository memberRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected MemberConsentService memberConsentServiceForTest;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate registrationJdbc;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager registrationEntityManager;

    // 테스트용 회원 정보 (기본값)
    protected static final String TEST_PASSWORD = "Test1234!";
    protected static final String TEST_NAME = "테스트유저";
    protected static final String TEST_NICKNAME = "테스트닉";
    protected static final String TEST_PHONE = "01012345678";
    protected static final LocalDate TEST_BIRTH = LocalDate.of(1990, 1, 1);

    protected Member testMember;
    protected String testLoginId;  // 각 테스트마다 고유
    protected String accessToken;
    protected String csrfToken;

    @BeforeEach
    void setUpBase() {
        // 각 테스트마다 고유한 loginId 생성
        testLoginId = "test" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
        // 기본 테스트 회원 생성
        // 약관 미동의 회원은 건강 기록을 쓸 수 없다 (TermsConsentInterceptor). 미동의 흐름을 보는 테스트만 끈다.
        testMember = createTestMember(testLoginId, TEST_PASSWORD, TEST_NAME, testMemberAgreesToTerms());
    }

    /** 기본 테스트 회원이 약관에 동의한 상태로 시작하는지 (약관 미동의 흐름을 보는 테스트는 false 로 덮어쓴다) */
    protected boolean testMemberAgreesToTerms() {
        return true;
    }

    /** 현재 필수 약관에 동의시킨다 (회원가입 또는 POST /member/terms 를 거친 것과 같은 상태) */
    protected void agreeTerms(Member member) {
        memberConsentServiceForTest.recordConsent(member, TermsAgreementFixtures.requiredOnly());
    }

    /**
     * 테스트 회원 생성 (고유한 전화번호 자동 생성, 현재 약관에 동의한 상태)
     */
    protected Member createTestMember(String loginId, String password, String name) {
        return createTestMember(loginId, password, name, true);
    }

    /**
     * 테스트 회원 생성. agreeTerms=false 면 약관 동의 기록이 없는 회원 (카카오 첫 가입·예전 회원과 같은 상태)
     */
    protected Member createTestMember(String loginId, String password, String name, boolean agreeTerms) {
        Member member = saveTestMember(loginId, password, name);
        if (agreeTerms) {
            agreeTerms(member);
        }
        return member;
    }

    private Member saveTestMember(String loginId, String password, String name) {
        // 전화번호도 고유하게 생성
        String uniquePhone = "010" + String.format("%08d", Math.abs(loginId.hashCode()) % 100000000);
        Member member = Member.builder()
            .loginId(loginId)
            .password(passwordEncoder.encode(password))
            .name(name)
            .nickName(TEST_NICKNAME + loginId.substring(0, 4))
            .phoneNumber(uniquePhone)
            .birth(TEST_BIRTH)
            .createdAt(java.time.LocalDateTime.now())
            .build();
        return memberRepository.save(member);
    }

    /**
     * 로그인하여 토큰 획득
     */
    protected LoginResponse login(String loginId, String password) throws Exception {
        LoginRequest request = new LoginRequest(loginId, password);

        MvcResult result = mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isOk())
            .andReturn();

        String csrfHeader = result.getResponse().getHeader("X-CSRF-TOKEN");
        // CSRF 토큰이 없으면 테스트용 더미 값 사용
        this.csrfToken = (csrfHeader != null) ? csrfHeader : "test-csrf-token";

        LoginResponse response = objectMapper.readValue(
            result.getResponse().getContentAsString(),
            LoginResponse.class
        );

        this.accessToken = response.token();
        return response;
    }

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    /** 저장소·EntityManager 를 직접 쓰는 테스트 준비 작업을 트랜잭션 하나로 (테스트 자체는 트랜잭션 밖) */
    protected void inTransaction(Runnable work) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> work.run());
    }

    /**
     * 테스트 트랜잭션 안에서 도는 테스트(@Transactional 을 직접 붙인 것)면 영속성 컨텍스트를 비운다.
     * 트랜잭션 밖이면 할 일이 없다 - 요청마다 새 영속성 컨텍스트로 다시 읽는다.
     */
    protected void flushAndClearIfInTransaction() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            registrationEntityManager.flush();
            registrationEntityManager.clear();
        }
    }

    /**
     * 스케줄과 그 복용 시각을 지정한 시각에 등록한 것으로 바꾼다 (D44: 등록 전 회차는 BEFORE_REGISTRATION).
     * 시각들은 등록 때부터 있던 것으로 보고 적용일(effective_from)을 비운다 (복용 시작일부터).
     * 지난 날짜부터 시작한 스케줄로 놓침·이행률을 보는 테스트가 "처음부터 앱에 등록해 둔" 상황을 만들 때 쓴다.
     * 트랜잭션 안이면 영속성 컨텍스트를 비워 다시 읽게 한다.
     */
    protected void registerScheduleAt(long scheduleId, java.time.LocalDateTime registeredAt) {
        boolean inTransaction = org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive();
        if (inTransaction) {
            registrationEntityManager.flush();
        }
        registrationJdbc.update("UPDATE medication_schedule SET created_at = ? WHERE medication_schedule_id = ?",
                registeredAt, scheduleId);
        // 등록 때부터 있던 시각 = 복용 시작일부터 적용 (effective_from NULL)
        registrationJdbc.update("UPDATE medication_time SET created_at = ?, effective_from = NULL "
                + "WHERE medication_schedule_id = ?", registeredAt, scheduleId);
        if (inTransaction) {
            registrationEntityManager.clear();
        }
    }

    /**
     * 기본 테스트 회원으로 로그인
     */
    protected void loginAsTestMember() throws Exception {
        login(testLoginId, TEST_PASSWORD);
    }

    /**
     * 인증된 요청을 위한 Authorization 헤더 값
     */
    protected String bearerToken() {
        return "Bearer " + accessToken;
    }
}
