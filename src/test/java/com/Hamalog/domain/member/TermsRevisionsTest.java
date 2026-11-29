package com.Hamalog.domain.member;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("필수 약관 개정 이력 - 재동의할 항목")
class TermsRevisionsTest {

    @Test
    @DisplayName("동의한 적 없으면 현재까지의 모든 필수 항목")
    void neverAgreed() {
        assertThat(TermsRevisions.missingConsents(null, "v2"))
                .containsExactly("ageOver14", "termsOfService", "privacyPolicy", "sensitiveInfo");
    }

    @Test
    @DisplayName("v1 동의 회원은 v2 에서 추가된 건강 정보 동의만")
    void agreedV1() {
        assertThat(TermsRevisions.missingConsents("v1", "v2")).containsExactly("sensitiveInfo");
    }

    @Test
    @DisplayName("최신 버전에 동의했으면 빈 목록")
    void upToDate() {
        assertThat(TermsRevisions.missingConsents("v2", "v2")).isEmpty();
    }

    @Test
    @DisplayName("이력에 없는 버전이면 모든 항목을 다시 받는다")
    void unknownVersion() {
        assertThat(TermsRevisions.missingConsents("v0", "v2"))
                .containsExactly("ageOver14", "termsOfService", "privacyPolicy", "sensitiveInfo");
    }
}
