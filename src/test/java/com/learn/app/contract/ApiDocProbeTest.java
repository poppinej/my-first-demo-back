package com.learn.app.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 验收 api-contract：契约端点可被测试直接读取，无需启动服务进程。 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiDocProbeTest {

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("GET /v3/api-docs 返回 200 与 JSON 契约")
    void apiDocsReturnsJsonContract() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("交互式文档页面不可访问且返回统一错误信封")
    void swaggerUiPathsAreNotExposed() throws Exception {
        for (String path : new String[] {"/swagger-ui/index.html", "/swagger-ui.html"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value(not(0)));
        }
    }

    @Test
    @DisplayName("契约只登记业务端点，排除开发设施与容器兜底出口")
    void contractListsOnlyBusinessPaths() throws Exception {
        JsonNode paths = contract().path("paths");
        List<String> names = new ArrayList<>();
        paths.fieldNames().forEachRemaining(names::add);

        assertThat(names)
                .containsExactlyInAnyOrder(
                        "/api/health",
                        "/api/home/ops-cards",
                        "/api/home/hot-posts",
                        "/api/home/attractions",
                        "/api/attractions",
                        "/api/attractions/{slug}",
                        "/api/cities",
                        "/api/auth/register",
                        "/api/auth/login",
                        "/api/auth/refresh",
                        "/api/auth/logout",
                        "/api/auth/me",
                        "/api/auth/verify/confirm",
                        "/api/auth/verify/resend",
                        "/api/posts",
                        "/api/posts/{id}",
                        "/api/posts/{id}/interactions",
                        "/api/posts/{id}/vote",
                        "/api/posts/{id}/collect",
                        "/api/posts/{id}/comments",
                        "/api/comments/{commentId}",
                        "/api/me/collections",
                        "/api/notifications",
                        "/api/notifications/read-all",
                        "/api/notifications/unread-count",
                        "/api/notifications/{id}/read",
                        "/api/assistant/chat",
                        "/api/assistant/conversations/latest");
    }

    @Test
    @DisplayName("/api/auth/me 成功响应的 data 含五个具名属性")
    void meResponsePayloadIsConcrete() throws Exception {
        JsonNode root = contract();
        JsonNode envelope =
                resolve(
                        root,
                        root.path("paths")
                                .path("/api/auth/me")
                                .path("get")
                                .path("responses")
                                .path("200")
                                .path("content")
                                .path("*/*")
                                .path("schema"));
        JsonNode dataSchema = resolve(root, envelope.path("properties").path("data"));

        List<String> fields = new ArrayList<>();
        dataSchema.path("properties").fieldNames().forEachRemaining(fields::add);

        assertThat(fields)
                .containsExactlyInAnyOrder("id", "email", "nickname", "status", "createdAt");
    }

    private JsonNode resolve(JsonNode root, JsonNode schema) {
        String ref = schema.path("$ref").asText("");
        if (ref.isEmpty()) {
            return schema;
        }
        return root.path("components")
                .path("schemas")
                .path(ref.substring(ref.lastIndexOf('/') + 1));
    }

    private JsonNode contract() throws Exception {
        String body =
                mockMvc.perform(get("/v3/api-docs"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);

        return new ObjectMapper().readTree(body);
    }
}
