package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.TestPropertySource;

/**
 * OpenAPI 문서를 build/openapi.json 으로 저장한다 (서버를 띄우지 않고, 포트 없이). 평소 테스트에서는 건너뛴다.
 *
 * <pre>
 *   OPENAPI_DUMP=1 ./gradlew test --tests 'com.Hamalog.e2e.OpenApiDumpTest' --rerun -x jacocoTestReport -x jacocoTestCoverageVerification
 *   diff &lt;(jq -S . docs/openapi.json) &lt;(jq -S . build/openapi.json)
 * </pre>
 *
 * <p>라이브러리(springdoc·Jackson) 업그레이드 전후로 앱에 보이는 API 문서가 바뀌었는지 볼 때 쓴다.
 * docs/openapi.json 스냅샷은 로컬 서버(/v3/api-docs)에서 받으므로 서버 설명을 기본값으로 맞춘다.
 */
@EnabledIfEnvironmentVariable(named = "OPENAPI_DUMP", matches = "1")
@TestPropertySource(properties = {
    "server.url=http://localhost:8080",
    "server.description=Local Development Server"
})
@DisplayName("OpenAPI 문서 저장 (OPENAPI_DUMP=1 일 때만)")
class OpenApiDumpTest extends BaseE2ETest {

    @Test
    @DisplayName("GET /v3/api-docs → build/openapi.json")
    void dump() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        Path out = Path.of("build", "openapi.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json, StandardCharsets.UTF_8);
    }
}
