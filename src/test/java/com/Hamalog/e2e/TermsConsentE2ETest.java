package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.member.MemberConsent;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.service.auth.MemberConsentService;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 약관 동의·회원가입 규칙 E2E (G3)
 */
@DisplayName("E2E: 약관 동의와 회원가입 규칙")
class TermsConsentE2ETest extends BaseE2ETest {

    @Autowired
    private MemberConsentRepository memberConsentRepository;

    @Autowired
    private MemberConsentService memberConsentService;

    /** 이 테스트는 약관 동의 기록이 없는 회원(카카오 가입자·예전 회원) 흐름을 본다 */
    @Override
    protected boolean testMemberAgreesToTerms() {
        return false;
    }

    private static final String REQUIRED_ALL_TRUE =
            "{\"ageOver14\":true,\"termsOfService\":true,\"privacyPolicy\":true, \"sensitiveInfo\": true}";

    private static String uniqueEmail() {
        return "terms" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
    }

    private ResultActions signup(String loginId, String password, String nickName, String agreementsJson) throws Exception {
        String body = String.format("""
                {"loginId":"%s","password":"%s","name":"하마","nickName":"%s",
                 "phoneNumber":"01055556666","birth":"1995-05-05","agreements":%s}
                """, loginId, password, nickName, agreementsJson);
        return mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String agreements(String required, String optional, String version) {
        return String.format("{\"required\":%s,\"optional\":%s,\"version\":\"%s\"}", required, optional, version);
    }

    @Nested
    @DisplayName("회원가입 (실제 요청처럼 트랜잭션 없이)")
    class SignupWithoutTestTransaction {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("약관에 동의하고 가입하면 로그인 응답에 약관 화면이 필요 없다고 나오고, 프로필에 동의 내역이 보인다")
        void signupStoresConsent() throws Exception {
            String email = uniqueEmail();
            signup(email, "Hamalog123!", "하마2",
                    agreements(REQUIRED_ALL_TRUE,
                            "{\"nightNotification\":true,\"marketing\":false,\"marketingThirdParty\":false}", "v2"))
                    .andExpect(status().isNoContent());

            LoginResponse login = login(email, "Hamalog123!");
            assertThat(login.termsConsentRequired()).isFalse();

            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accountType").value("EMAIL"))
                    .andExpect(jsonPath("$.nickName").value("하마2"))
                    .andExpect(jsonPath("$.termsVersion").value("v2"))
                    .andExpect(jsonPath("$.termsAgreedAt").isNotEmpty())
                    .andExpect(jsonPath("$.termsConsentRequired").value(false))
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreed").value(true))
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreedAt").isNotEmpty())
                    .andExpect(jsonPath("$.optionalConsents.marketing.agreed").value(false))
                    .andExpect(jsonPath("$.optionalConsents.marketingThirdParty.agreed").value(false));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("약관 버전이 다르면 400 TERMS_VERSION_MISMATCH 이고 회원도 만들어지지 않는다 (롤백)")
        void versionMismatchRollsBackSignup() throws Exception {
            String email = uniqueEmail();
            signup(email, "Hamalog123!", "하마", agreements(REQUIRED_ALL_TRUE, "null", "v0"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("TERMS_VERSION_MISMATCH"));

            assertThat(memberRepository.findByLoginId(email)).isEmpty();
        }
    }

    @Test
    @DisplayName("필수 약관 미동의는 400, violations 에 항목 경로와 한국어 메시지")
    void requiredTermMissingIsRejected() throws Exception {
        signup(uniqueEmail(), "Hamalog123!", "하마",
                agreements("{\"ageOver14\":false,\"termsOfService\":true,\"privacyPolicy\":true, \"sensitiveInfo\": true}", "null", "v2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.violations['agreements.required.ageOver14']")
                        .value("만 14세 이상만 가입할 수 있어요. 만 14세 이상 항목에 동의해 주세요."));
    }

    @Test
    @DisplayName("필수 약관 항목을 빠뜨려도(null) false 와 같이 400 INVALID_INPUT + violations (예전엔 violations 없는 TERMS_REQUIRED_NOT_AGREED)")
    void requiredTermOmittedIsRejectedWithViolations() throws Exception {
        signup(uniqueEmail(), "Hamalog123!", "하마",
                agreements("{\"ageOver14\":true,\"termsOfService\":true,\"privacyPolicy\":true}", "null", "v2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.violations['agreements.required.sensitiveInfo']").value("건강 정보 처리에 동의해 주세요."));
    }

    @Test
    @DisplayName("약관 동의 없이 가입하면 400")
    void agreementsMissingIsRejected() throws Exception {
        mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"x@hamalog.com","password":"Hamalog123!","name":"하마","nickName":"하마",
                         "phoneNumber":"01055556666","birth":"1995-05-05"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.agreements").exists());
    }

    @Test
    @DisplayName("가입 비밀번호도 변경과 같은 규칙(8~20자, 영문·숫자·특수문자)이고 한국어 메시지를 준다")
    void signupPasswordRule() throws Exception {
        signup(uniqueEmail(), "password123", "하마", agreements(REQUIRED_ALL_TRUE, "null", "v2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.password")
                        .value("비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요."));
    }

    @Nested
    @DisplayName("v1 약관에 동의한 회원의 재동의 (D42: 건강 정보 처리 추가)")
    class ReConsentFromV1 {

        private Long v1MemberId;
        private LocalDateTime v1AgreedAt;

        private void makeV1Member() {
            v1MemberId = testMember.getMemberId();
            v1AgreedAt = LocalDateTime.of(2026, 1, 1, 9, 0);
            memberConsentRepository.findByMember_MemberId(v1MemberId).ifPresent(memberConsentRepository::delete);
            memberConsentRepository.flush();
            MemberConsent v1 = new MemberConsent(testMember, "v1", v1AgreedAt);
            v1.agreeRequiredTerms("v1", java.util.List.of("ageOver14", "termsOfService", "privacyPolicy"), v1AgreedAt);
            memberConsentRepository.saveAndFlush(v1);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("missingConsents = [sensitiveInfo] 이고, 그 항목만 보내 재동의하면 기존 항목의 동의 시각은 그대로")
        void reConsentOnlyMissingItem() throws Exception {
            makeV1Member();
            loginAsTestMember();

            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.termsConsentRequired").value(true))
                    .andExpect(jsonPath("$.currentTermsVersion").value("v2"))
                    .andExpect(jsonPath("$.missingConsents[0]").value("sensitiveInfo"))
                    .andExpect(jsonPath("$.missingConsents.length()").value(1));

            mockMvc.perform(post("/member/terms")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements("{\"sensitiveInfo\":true}", null, "v2")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.termsConsentRequired").value(false))
                    .andExpect(jsonPath("$.missingConsents.length()").value(0));

            MemberConsent after = memberConsentRepository.findByMember_MemberId(v1MemberId).orElseThrow();
            assertThat(after.getTermsOfServiceAgreedAt()).isEqualTo(v1AgreedAt);
            assertThat(after.getPrivacyPolicyAgreedAt()).isEqualTo(v1AgreedAt);
            assertThat(after.getSensitiveInfoAgreedAt()).isAfter(v1AgreedAt);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("빠진 항목(sensitiveInfo)을 보내지 않으면 400 INVALID_INPUT + violations['required.sensitiveInfo']")
        void reConsentWithoutMissingItemRejected() throws Exception {
            makeV1Member();
            loginAsTestMember();

            mockMvc.perform(post("/member/terms")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements("{\"ageOver14\":true,\"termsOfService\":true,\"privacyPolicy\":true}", null, "v2")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.violations['required.sensitiveInfo']").value("건강 정보 처리에 동의해 주세요."));
        }
    }

    @Nested
    @DisplayName("약관 동의 기록이 없는 회원 (카카오 가입자·예전 회원)")
    class MemberWithoutConsent {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("로그인하면 약관 화면이 필요하고, POST /member/terms 후에는 필요 없어진다")
        void agreeAfterLogin() throws Exception {
            LoginResponse before = login(testLoginId, TEST_PASSWORD);
            assertThat(before.termsConsentRequired()).isTrue();
            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.termsAgreedAt").doesNotExist())
                    .andExpect(jsonPath("$.termsConsentRequired").value(true))
                    .andExpect(jsonPath("$.optionalConsents.marketing.agreed").value(false));

            mockMvc.perform(post("/member/terms")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements(REQUIRED_ALL_TRUE,
                                    "{\"nightNotification\":false,\"marketing\":true,\"marketingThirdParty\":false}", "v2")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.termsVersion").value("v2"))
                    .andExpect(jsonPath("$.termsConsentRequired").value(false))
                    .andExpect(jsonPath("$.optionalConsents.marketing.agreed").value(true));

            assertThat(login(testLoginId, TEST_PASSWORD).termsConsentRequired()).isFalse();
            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$.termsAgreedAt").isNotEmpty());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("PUT /member/consents 는 약관 동의 전엔 409, 동의 후엔 선택 항목만 바꾼다")
        void toggleOptionalConsents() throws Exception {
            loginAsTestMember();
            mockMvc.perform(put("/member/consents")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nightNotification\":true}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("TERMS_NOT_AGREED"));

            mockMvc.perform(post("/member/terms")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements(REQUIRED_ALL_TRUE, "null", "v2")))
                    .andExpect(status().isOk());

            mockMvc.perform(put("/member/consents")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nightNotification\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreed").value(true))
                    .andExpect(jsonPath("$.optionalConsents.marketing.agreed").value(false));

            mockMvc.perform(put("/member/consents")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nightNotification\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreed").value(false))
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreedAt").doesNotExist());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("회원을 최종 삭제하면 동의 기록도 함께 지워진다 (ON DELETE CASCADE)")
        void consentDeletedWithMember() {
            // 로그인하면 refresh_tokens 행이 생겨 H2(엔티티 DDL)에서 회원 삭제가 막히므로 서비스로 바로 기록한다
            memberConsentService.recordConsent(testMember, TermsAgreementFixtures.requiredOnly());
            Long memberId = testMember.getMemberId();
            assertThat(memberConsentRepository.findByMember_MemberId(memberId)).isPresent();

            memberRepository.deleteById(memberId);

            assertThat(memberConsentRepository.findByMember_MemberId(memberId)).isEmpty();
        }

        @Test
        @DisplayName("POST /member/terms 에 필수 약관 false 가 있으면 400")
        void requiredFalseRejected() throws Exception {
            loginAsTestMember();
            mockMvc.perform(post("/member/terms")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements("{\"ageOver14\":true,\"termsOfService\":true,\"privacyPolicy\":false, \"sensitiveInfo\": true}",
                                    "null", "v2")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations['required.privacyPolicy']").exists());
        }

        @Test
        @DisplayName("인증 없이 약관 동의를 보내면 401")
        void requiresAuthentication() throws Exception {
            mockMvc.perform(post("/member/terms")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(agreements(REQUIRED_ALL_TRUE, "null", "v2")))
                    .andExpect(status().isUnauthorized());
        }
    }
}
