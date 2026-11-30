package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * 회귀(배포 리허설): `Accept: *\/*`(React Native fetch 기본값)로 부르면 JSON 응답의 Content-Type 이 text/plain 이었다.
 * text/plain 으로 온 JSON 요청 본문을 읽는 기능은 그대로 둔다.
 */
@DisplayName("E2E: JSON 응답은 Accept 가 */* 여도 application/json, text/plain 요청 본문은 계속 읽는다")
class JsonContentTypeE2ETest extends BaseE2ETest {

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
}
