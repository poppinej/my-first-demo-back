package com.learn.app.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 mcp-local-info：get_local_info 返回固定文案、可注入时钟的本地信息与受限字段集合。 */
class LocalInfoServiceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-15T00:00:00Z");

    private final LocalInfoService service =
            new LocalInfoService(Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC));

    @Test
    @DisplayName("返回固定问候文案与服务器当前时间")
    void returnsGreetingAndServerTime() {
        LocalInfoResult result = service.getLocalInfo();

        assertThat(result.message()).isEqualTo("你好 我这边是mcp测试");
        assertThat(result.serverTime()).isEqualTo("2026-12-15T00:00:00Z");
    }

    @Test
    @DisplayName("主机名、操作系统与 JDK 版本均为非空字符串")
    void returnsNonBlankLocalInfo() {
        LocalInfoResult result = service.getLocalInfo();

        assertThat(result.hostname()).isNotBlank();
        assertThat(result.os()).isNotBlank();
        assertThat(result.javaVersion()).isNotBlank();
    }

    @Test
    @DisplayName("序列化结果只包含五个约定字段")
    void serializesOnlyAllowedFields() {
        LocalInfoResult result = service.getLocalInfo();
        JsonNode json = new ObjectMapper().valueToTree(result);

        List<String> fieldNames = new ArrayList<>();
        json.fieldNames().forEachRemaining(fieldNames::add);

        assertThat(fieldNames)
                .containsExactlyInAnyOrder(
                        "message", "hostname", "os", "javaVersion", "serverTime");
    }
}
