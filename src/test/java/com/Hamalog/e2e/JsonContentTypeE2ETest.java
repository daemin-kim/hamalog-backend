package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TextPlainJsonHttpMessageConverter;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * 회귀(배포 리허설): `Accept: *\/*`(React Native fetch 기본값)로 부르면 JSON 응답의 Content-Type 이 text/plain 이었다.
 * text/plain 으로 온 JSON 요청 본문을 읽는 기능은 그대로 둔다.
 */
@DisplayName("E2E: JSON 응답은 Accept 가 */* 여도 application/json, text/plain 요청 본문은 계속 읽는다")
class JsonContentTypeE2ETest extends BaseE2ETest {

    @Autowired
    private RequestMappingHandlerAdapter handlerAdapter;

    @Test
    @DisplayName("GET /report, /hama, /member/profile 은 Accept */* 에 application/json")
    void jsonResponsesAreApplicationJson() throws Exception {
        loginAsTestMember();
        for (String path : new String[] {"/report", "/hama", "/member/profile"}) {
            mockMvc.perform(get(path).header("Authorization", bearerToken()).accept(MediaType.ALL))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        }
    }

    @Test
    @DisplayName("text/plain 으로 보낸 JSON 본문(RN FormData 파트 등)도 읽고, 응답은 application/json")
    void textPlainJsonBodyStillReadable() throws Exception {
        mockMvc.perform(post("/auth/check-email")
                        .contentType(MediaType.TEXT_PLAIN)
                        .accept(MediaType.ALL)
                        .content("{\"loginId\":\"nobody-" + System.nanoTime() + "@hamalog.com\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").exists());
    }

    @Test
    @DisplayName("약 등록 FormData 의 data 파트가 text/plain 이어도 등록된다 (RN)")
    void textPlainDataPartOfScheduleCreate() throws Exception {
        loginAsTestMember();
        String data = String.format("""
                {"name": "텍스트파트약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, LocalDate.of(2026, 11, 29));

        mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.TEXT_PLAIN_VALUE, data.getBytes()))
                        .header("Authorization", bearerToken())
                        .accept(MediaType.ALL))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("텍스트파트약"));
    }

    @Test
    @DisplayName("변환기 설정: text/plain JSON 변환기가 맨 앞, Jackson JSON 변환기도 text/plain 을 읽는다")
    void converterSetup() {
        List<HttpMessageConverter<?>> converters = handlerAdapter.getMessageConverters();

        assertThat(converters.get(0)).isInstanceOf(TextPlainJsonHttpMessageConverter.class);
        assertThat(converters)
                .filteredOn(c -> c.getClass().getSimpleName().contains("Jackson")
                        && c.getSupportedMediaTypes().contains(MediaType.APPLICATION_JSON))
                .isNotEmpty()
                .allSatisfy(c -> assertThat(c.getSupportedMediaTypes()).contains(MediaType.TEXT_PLAIN));
    }
}
