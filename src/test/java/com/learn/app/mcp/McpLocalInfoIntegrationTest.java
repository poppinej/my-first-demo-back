package com.learn.app.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** 验收 mcp-local-info：MCP 客户端经 SSE 完成握手、发现工具并调用 get_local_info。 */
// SSE 是长连接，测试上下文关闭时用立即停机避免优雅停机等待连接结束
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.shutdown=immediate")
class McpLocalInfoIntegrationTest {

    @LocalServerPort private int port;

    @Test
    @Timeout(120)
    @DisplayName("经 SSE 连接后仅声明 tools 能力，可发现并调用 get_local_info")
    void discoversAndCallsLocalInfoOverSse() throws Exception {
        HttpClientSseClientTransport transport =
                HttpClientSseClientTransport.builder("http://localhost:" + port)
                        .sseEndpoint("/sse")
                        .build();

        try (McpSyncClient client =
                McpClient.sync(transport)
                        .requestTimeout(Duration.ofSeconds(10))
                        .initializationTimeout(Duration.ofSeconds(10))
                        .build()) {
            McpSchema.InitializeResult init = client.initialize();

            assertThat(init.capabilities().tools()).isNotNull();
            assertThat(init.capabilities().resources()).isNull();
            assertThat(init.capabilities().prompts()).isNull();
            assertThat(init.capabilities().completions()).isNull();
            assertThat(init.capabilities().experimental()).isNull();
            // MCP Java SDK 0.10.0 默认携带 logging 能力，无配置可关闭
            assertThat(init.capabilities().logging()).isNotNull();

            McpSchema.ListToolsResult list = client.listTools();
            McpSchema.Tool tool =
                    list.tools().stream()
                            .filter(t -> "get_local_info".equals(t.name()))
                            .findFirst()
                            .orElseThrow();

            assertThat(tool.description()).isNotBlank();
            assertThat(tool.inputSchema().properties()).isNullOrEmpty();
            assertThat(tool.inputSchema().required()).isNullOrEmpty();

            McpSchema.CallToolResult call =
                    client.callTool(new McpSchema.CallToolRequest("get_local_info", Map.of()));

            assertThat(call.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(call.content()).isNotEmpty();
            assertThat(call.content().get(0)).isInstanceOf(McpSchema.TextContent.class);
            String text = ((McpSchema.TextContent) call.content().get(0)).text();

            JsonNode json = new ObjectMapper().readTree(text);
            assertThat(json.get("message").asText()).isEqualTo("你好 我这边是mcp测试");
            assertThat(json.get("hostname").asText()).isNotBlank();
            assertThat(json.get("os").asText()).isNotBlank();
            assertThat(json.get("javaVersion").asText()).isNotBlank();
            assertThat(Instant.parse(json.get("serverTime").asText())).isNotNull();

            List<String> fieldNames = new ArrayList<>();
            json.fieldNames().forEachRemaining(fieldNames::add);
            assertThat(fieldNames)
                    .containsExactlyInAnyOrder(
                            "message", "hostname", "os", "javaVersion", "serverTime");
        }
    }
}
