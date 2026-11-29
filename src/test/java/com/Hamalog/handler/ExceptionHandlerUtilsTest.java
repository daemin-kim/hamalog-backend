package com.Hamalog.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.Hamalog.security.filter.TrustedProxyService;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("ExceptionHandlerUtils 테스트")
class ExceptionHandlerUtilsTest {

    private final ExceptionHandlerUtils utils = new ExceptionHandlerUtils(mock(TrustedProxyService.class));

    @Test
    @DisplayName("오류 로그 문맥의 쿼리에서 검색어(keyword) 원문을 가린다 (약 이름 = 건강 정보)")
    void masksSearchKeywordInRequestQuery() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/medication-schedule/search/2");
        request.setQueryString("keyword=%ED%83%80%EC%9D%B4%EB%A0%88%EB%86%80&page=0");

        Map<String, Object> context = utils.createErrorContext(new RuntimeException("forbidden"), request, ErrorSeverity.LOW);

        assertThat(context.get("request_query")).isEqualTo("keyword=***&page=0");
        assertThat(context.get("request_path")).isEqualTo("/medication-schedule/search/2");
    }
}
