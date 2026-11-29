package com.Hamalog.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SensitiveDataMasker 테스트 (자유 텍스트·검색어)")
class SensitiveDataMaskerTest {

    @Test
    @DisplayName("자유 텍스트는 원문 대신 글자 수만 남긴다")
    void maskText() {
        assertThat(SensitiveDataMasker.maskText("타이레놀")).isEqualTo("***(4자)").doesNotContain("타이레놀");
        assertThat(SensitiveDataMasker.maskText("")).isEqualTo("***(0자)");
        assertThat(SensitiveDataMasker.maskText(null)).isEqualTo("***");
    }

    @Test
    @DisplayName("쿼리 문자열의 keyword 값만 가리고 나머지 파라미터는 그대로")
    void maskQueryString() {
        assertThat(SensitiveDataMasker.maskQueryString("keyword=%ED%83%80&page=0&size=20"))
                .isEqualTo("keyword=***&page=0&size=20");
        assertThat(SensitiveDataMasker.maskQueryString("page=0&keyword=vitamin")).isEqualTo("page=0&keyword=***");
        assertThat(SensitiveDataMasker.maskQueryString("Keyword=x")).isEqualTo("Keyword=***");
        // 이름에 keyword 가 들어간 다른 파라미터는 건드리지 않는다
        assertThat(SensitiveDataMasker.maskQueryString("mykeyword=x&date=2026-11-29")).isEqualTo("mykeyword=x&date=2026-11-29");
        assertThat(SensitiveDataMasker.maskQueryString(null)).isNull();
        assertThat(SensitiveDataMasker.maskQueryString("")).isEmpty();
    }
}
