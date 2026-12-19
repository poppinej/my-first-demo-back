package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.auth.security.AuthCookies;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.entity.AssistantMessageEntity;
import com.learn.app.entity.AssistantMessageRole;
import com.learn.app.repository.AssistantStore;
import com.learn.app.service.AssistantPromptMessage;
import com.learn.app.service.AssistantPrompts;
import com.learn.app.service.KnowledgeItem;
import com.learn.app.service.KnowledgeKind;
import com.learn.app.support.AuthUserFixtures;
import com.learn.app.support.FakeAssistantModelGateway;
import com.learn.app.support.FakeKnowledgeRetriever;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 验收助手端点的状态码矩阵、统一信封、SSE 事件协议与会话恢复。
 *
 * <p>模型网关用 {@link FakeAssistantModelGateway} 替身（{@code @Primary}），会话与消息走真实
 * MySQL；真库在整个测试类内共享，所以每个用例都用自己新建的账号，断言只针对本用例创建的标识。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AssistantControllerTest {

    private static final String PASSWORD = "password123";
    private static final Instant USER_CREATED_AT = Instant.parse("2025-12-01T00:00:00Z");
    private static final AtomicInteger USER_IDS = new AtomicInteger(9900);
    private static final String TIMESTAMP_PATTERN =
            "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z";
    private static final Set<String> ENVELOPE_KEYS = Set.of("code", "message", "data");
    private static final Set<String> MESSAGE_KEYS = Set.of("id", "role", "content", "createdAt");

    /** 用确定性替身顶替真实模型网关与知识检索器；容器中对应的真实 bean 由 {@code @Primary} 让位。 */
    @TestConfiguration
    static class FakeGatewayConfig {

        @Bean
        @Primary
        FakeAssistantModelGateway fakeAssistantModelGateway() {
            return new FakeAssistantModelGateway();
        }

        @Bean
        @Primary
        FakeKnowledgeRetriever fakeKnowledgeRetriever() {
            return new FakeKnowledgeRetriever();
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private TokenService tokens;
    @Autowired private FakeAssistantModelGateway gateway;
    @Autowired private FakeKnowledgeRetriever retriever;
    @Autowired private AssistantStore store;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void resetGateway() {
        gateway.reset();
        retriever.reset();
    }

    // ---- 鉴权与媒体类型 ----

    @Test
    @DisplayName("未登录发送消息：401/40100 统一 JSON 信封且不建立 SSE、不调用模型")
    void chatWithoutCredentialIs401JsonEnvelope() throws Exception {
        MvcResult result = perform(chatRequest(null, "你好"), null);

        JsonNode body = assertJsonEnvelope(result, 401, 40100);
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("未登录读取最近会话：401/40100 统一 JSON 信封")
    void latestWithoutCredentialIs401JsonEnvelope() throws Exception {
        MvcResult result = perform(get("/api/assistant/conversations/latest"), null);

        JsonNode body = assertJsonEnvelope(result, 401, 40100);
        assertThat(body.get("data").isNull()).isTrue();
    }

    @Test
    @DisplayName("无效凭证：401/40100 统一 JSON 信封且不建立 SSE")
    void invalidCredentialIs401JsonEnvelope() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        Account bogus = new Account("not-a-real-token", active.userId());

        JsonNode body = assertJsonEnvelope(perform(chatRequest(null, "你好"), bogus), 401, 40100);
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("账号锁定：发送消息与最近会话都返回 423/42300 统一 JSON 信封")
    void lockedAccountIs423JsonEnvelopeOnBothEndpoints() throws Exception {
        Account locked = account(UserStatus.LOCKED);

        assertJsonEnvelope(perform(chatRequest(null, "你好"), locked), 423, 42300);
        assertThat(gateway.callCount()).isZero();

        assertJsonEnvelope(perform(get("/api/assistant/conversations/latest"), locked), 423, 42300);
    }

    @Test
    @DisplayName("非 JSON 请求体：415/41500 统一 JSON 信封且不写库不调用模型")
    void nonJsonBodyIs415JsonEnvelope() throws Exception {
        Account active = account(UserStatus.ACTIVE);

        MvcResult result =
                perform(
                        post("/api/assistant/chat")
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("content=hi"),
                        active);

        JsonNode body = assertJsonEnvelope(result, 415, 41500);
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(gateway.callCount()).isZero();
        assertThat(store.findLatestConversation(Long.parseLong(active.userId()))).isEmpty();
    }

    // ---- 请求校验 ----

    @Test
    @DisplayName("空白或缺失 content：400/40000，data.fields 含 content 且不写库不调用模型")
    void blankContentIs400WithContentField() throws Exception {
        Account active = account(UserStatus.ACTIVE);

        for (String raw : List.of("{\"content\":\"   \"}", "{}")) {
            MvcResult result =
                    perform(
                            post("/api/assistant/chat")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(raw),
                            active);
            JsonNode body = assertJsonEnvelope(result, 400, 40000);
            assertFieldViolation(body, "content");
        }
        assertThat(gateway.callCount()).isZero();
        assertThat(store.findLatestConversation(Long.parseLong(active.userId()))).isEmpty();
    }

    @Test
    @DisplayName("trim 后超过 500 字符：400/40000，field=content，不写库不调用模型")
    void contentOver500AfterTrimIs400WithContentField() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        String tooLong = "  " + "字".repeat(501) + "  ";

        MvcResult result = perform(chatRequest(null, tooLong), active);

        JsonNode body = assertJsonEnvelope(result, 400, 40000);
        assertFieldViolation(body, "content");
        assertThat(gateway.callCount()).isZero();
        assertThat(store.findLatestConversation(Long.parseLong(active.userId()))).isEmpty();
    }

    @Test
    @DisplayName("trim 后恰好 500 字符：200 SSE 正常完成并保存 trim 后的用户消息")
    void contentOfExactly500AfterTrimStartsStream() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("收到");
        String body500 = "a".repeat(500);

        MvcResult started = perform(chatRequest(null, "  " + body500 + "  "), active);

        assertThat(started.getResponse().getStatus()).isEqualTo(200);
        List<JsonNode> events = sseEvents(started);
        assertThat(events.get(0).get("type").asText()).isEqualTo("meta");
        assertThat(events.get(events.size() - 1).get("type").asText()).isEqualTo("done");

        long conversationId = Long.parseLong(events.get(0).get("conversationId").asText());
        List<AssistantMessageEntity> stored = store.findRecentMessages(conversationId, 10);
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(stored.get(0).getContent()).isEqualTo(body500);
    }

    @Test
    @DisplayName("非法 conversationId：400/40000，field=conversationId，不写库不调用模型")
    void malformedConversationIdIs400WithConversationIdField() throws Exception {
        Account active = account(UserStatus.ACTIVE);

        for (String malformed : List.of("abc", "-1", "1.5", "9223372036854775808")) {
            MvcResult result = perform(chatRequest(malformed, "你好"), active);
            JsonNode body = assertJsonEnvelope(result, 400, 40000);
            assertFieldViolation(body, "conversationId");
        }
        assertThat(gateway.callCount()).isZero();
        assertThat(store.findLatestConversation(Long.parseLong(active.userId()))).isEmpty();
    }

    @Test
    @DisplayName("他人或不存在的会话：404/40400 统一 JSON 信封且不泄漏内容、不新增消息")
    void foreignOrUnknownConversationIs404JsonEnvelope() throws Exception {
        Account owner = account(UserStatus.ACTIVE);
        Account stranger = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("仅主人可见");
        String ownerConversationId = startChatAndGetConversationId(owner, "主人的秘密");
        gateway.reset();

        MvcResult foreign = perform(chatRequest(ownerConversationId, "你是谁"), stranger);
        JsonNode foreignBody = assertJsonEnvelope(foreign, 404, 40400);
        assertThat(foreignBody.get("data").isNull()).isTrue();
        assertThat(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("仅主人可见")
                .doesNotContain("主人的秘密");

        MvcResult unknown = perform(chatRequest("999999999999", "你是谁"), stranger);
        JsonNode unknownBody = assertJsonEnvelope(unknown, 404, 40400);
        assertThat(unknownBody).isEqualTo(foreignBody);

        assertThat(gateway.callCount()).isZero();
        assertThat(store.findRecentMessages(Long.parseLong(ownerConversationId), 10)).hasSize(2);
        assertThat(store.findLatestConversation(Long.parseLong(stranger.userId()))).isEmpty();
    }

    // ---- SSE 协议与会话恢复 ----

    @Test
    @DisplayName("新会话：200 text/event-stream，meta → delta → done，delta 拼接等于落库助手消息")
    void chatStreamsMetaDeltaDoneAndPersistsReply() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("你好，", "旅行者");

        MvcResult started = perform(chatRequest(null, "  你好  "), active);

        assertThat(started.getResponse().getStatus()).isEqualTo(200);
        assertThat(started.getResponse().getContentType())
                .contains(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(started.getResponse().getHeader("Cache-Control")).contains("no-cache");
        List<JsonNode> events = sseEvents(started);

        assertThat(events).hasSize(4);
        JsonNode meta = events.get(0);
        assertThat(meta.get("type").asText()).isEqualTo("meta");
        assertThat(meta.get("conversationId").isTextual()).isTrue();
        assertThat(meta.get("conversationId").asText()).matches("\\d+");
        assertThat(keys(meta)).isEqualTo(Set.of("type", "conversationId"));

        JsonNode firstDelta = events.get(1);
        assertThat(firstDelta.get("type").asText()).isEqualTo("delta");
        assertThat(firstDelta.get("content").asText()).isEqualTo("你好，");
        assertThat(keys(firstDelta)).isEqualTo(Set.of("type", "content"));
        JsonNode secondDelta = events.get(2);
        assertThat(secondDelta.get("type").asText()).isEqualTo("delta");
        assertThat(secondDelta.get("content").asText()).isEqualTo("旅行者");

        JsonNode done = events.get(3);
        assertThat(done.get("type").asText()).isEqualTo("done");
        assertThat(done.get("conversationId").asText())
                .isEqualTo(meta.get("conversationId").asText());
        assertThat(done.get("messageId").isTextual()).isTrue();
        assertThat(done.get("messageId").asText()).matches("\\d+");
        assertThat(keys(done)).isEqualTo(Set.of("type", "conversationId", "messageId"));

        String joinedDeltas =
                firstDelta.get("content").asText() + secondDelta.get("content").asText();
        long conversationId = Long.parseLong(meta.get("conversationId").asText());
        List<AssistantMessageEntity> stored = store.findRecentMessages(conversationId, 10);
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(stored.get(0).getContent()).isEqualTo("你好");
        assertThat(stored.get(1).getRole()).isEqualTo(AssistantMessageRole.ASSISTANT);
        assertThat(stored.get(1).getContent()).isEqualTo(joinedDeltas);
        assertThat(String.valueOf(stored.get(1).getId())).isEqualTo(done.get("messageId").asText());
        assertThat(store.findOwnedConversation(conversationId, Long.parseLong(active.userId())))
                .isPresent();

        assertThat(gateway.callCount()).isEqualTo(1);
        List<AssistantPromptMessage> request = gateway.lastRequest();
        assertThat(request).hasSize(2);
        assertThat(request.get(0).role()).isEqualTo(AssistantPromptMessage.Role.SYSTEM);
        assertThat(request.get(0).content()).isEqualTo(AssistantPrompts.SYSTEM_PROMPT);
        assertThat(request.get(1).role()).isEqualTo(AssistantPromptMessage.Role.USER);
        assertThat(request.get(1).content()).isEqualTo("你好");
    }

    @Test
    @DisplayName("知识检索命中：网关首条系统消息含资料块与来源名，SSE 与落库助手正文不含资料块")
    void chatInjectsRetrievedKnowledgeIntoSystemPrompt() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        retriever.respondWith(
                new KnowledgeItem(
                        KnowledgeKind.ATTRACTION, "故宫博物院（北京）", "景点：故宫博物院\n开放时间：08:30-17:00"));
        gateway.respondWithChunks("推荐故宫");

        MvcResult started = perform(chatRequest(null, "北京去哪玩"), active);
        List<JsonNode> events = sseEvents(started);

        assertThat(events.get(0).get("type").asText()).isEqualTo("meta");
        assertThat(events.get(events.size() - 1).get("type").asText()).isEqualTo("done");
        List<AssistantPromptMessage> request = gateway.lastRequest();
        assertThat(request.get(0).role()).isEqualTo(AssistantPromptMessage.Role.SYSTEM);
        assertThat(request.get(0).content())
                .startsWith(AssistantPrompts.SYSTEM_PROMPT + "\n\n")
                .contains("【平台知识资料】", "[景点] 故宫博物院（北京）");
        assertThat(request.get(1))
                .isEqualTo(new AssistantPromptMessage(AssistantPromptMessage.Role.USER, "北京去哪玩"));
        long conversationId = Long.parseLong(events.get(0).get("conversationId").asText());
        List<AssistantMessageEntity> stored = store.findRecentMessages(conversationId, 10);
        assertThat(stored).hasSize(2);
        assertThat(stored.get(1).getRole()).isEqualTo(AssistantMessageRole.ASSISTANT);
        assertThat(stored.get(1).getContent()).isEqualTo("推荐故宫").doesNotContain("【平台知识资料】");
    }

    @Test
    @DisplayName("续接本人会话：meta 与 done 沿用请求的 conversationId，消息按时间顺序追加")
    void continuingOwnedConversationReusesConversationId() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("第一答");
        String conversationId = startChatAndGetConversationId(active, "第一问");

        gateway.respondWithChunks("第二答");
        MvcResult started = perform(chatRequest(conversationId, "第二问"), active);
        List<JsonNode> events = sseEvents(started);

        assertThat(events.get(0).get("type").asText()).isEqualTo("meta");
        assertThat(events.get(0).get("conversationId").asText()).isEqualTo(conversationId);
        JsonNode done = events.get(events.size() - 1);
        assertThat(done.get("type").asText()).isEqualTo("done");
        assertThat(done.get("conversationId").asText()).isEqualTo(conversationId);

        assertThat(
                        store.findLatestConversation(Long.parseLong(active.userId()))
                                .orElseThrow()
                                .getId())
                .isEqualTo(Long.parseLong(conversationId));
        List<AssistantMessageEntity> stored =
                store.findRecentMessages(Long.parseLong(conversationId), 10);
        assertThat(stored)
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("第一问", "第一答", "第二问", "第二答");
    }

    @Test
    @DisplayName("模型失败：流内 error(50300, 中文且不含异常细节)，保留用户消息、无助手消息")
    void gatewayFailureEmitsErrorFrameAndKeepsOnlyUserMessage() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.failWith(new IllegalStateException("upstream secret token=abc"));

        MvcResult started = perform(chatRequest(null, "你好"), active);
        List<JsonNode> events = sseEvents(started);

        assertThat(events).hasSize(2);
        JsonNode meta = events.get(0);
        assertThat(meta.get("type").asText()).isEqualTo("meta");
        JsonNode error = events.get(1);
        assertThat(error.get("type").asText()).isEqualTo("error");
        assertThat(error.get("code").asInt()).isEqualTo(50300);
        assertThat(error.get("message").isTextual()).isTrue();
        assertThat(error.get("message").asText()).isNotBlank();
        assertThat(error.get("message").asText()).containsPattern("[\\u4e00-\\u9fa5]");
        assertThat(error.get("message").asText())
                .doesNotContain("Exception")
                .doesNotContain("upstream")
                .doesNotContain("secret")
                .doesNotContain("token=abc")
                .doesNotContain("at java.");
        assertThat(keys(error)).isEqualTo(Set.of("type", "code", "message"));
        assertThat(events).noneMatch(event -> "done".equals(event.path("type").asText()));

        long conversationId = Long.parseLong(meta.get("conversationId").asText());
        List<AssistantMessageEntity> stored = store.findRecentMessages(conversationId, 10);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(stored.get(0).getContent()).isEqualTo("你好");

        JsonNode latest =
                mapper.readTree(
                                perform(get("/api/assistant/conversations/latest"), active)
                                        .getResponse()
                                        .getContentAsString(StandardCharsets.UTF_8))
                        .get("data");
        assertThat(latest.get("messages")).hasSize(1);
        assertThat(latest.at("/messages/0/role").asText()).isEqualTo("user");
    }

    @Test
    @DisplayName("模型空白输出：流以 error(50300) 结束且不保存空助手消息")
    void blankModelOutputEmitsErrorFrameWithoutAssistantMessage() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("   ", "\n");

        MvcResult started = perform(chatRequest(null, "你好"), active);
        List<JsonNode> events = sseEvents(started);

        assertThat(events.get(0).get("type").asText()).isEqualTo("meta");
        JsonNode last = events.get(events.size() - 1);
        assertThat(last.get("type").asText()).isEqualTo("error");
        assertThat(last.get("code").asInt()).isEqualTo(50300);
        assertThat(last.get("message").asText()).isNotBlank();
        assertThat(events).noneMatch(event -> "done".equals(event.path("type").asText()));

        long conversationId = Long.parseLong(events.get(0).get("conversationId").asText());
        List<AssistantMessageEntity> stored = store.findRecentMessages(conversationId, 10);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    @Test
    @DisplayName("Accept 为 application/json 时建流前错误仍是 JSON 信封而不是 406")
    void acceptJsonKeepsJsonEnvelopeForPreStreamErrors() throws Exception {
        Account active = account(UserStatus.ACTIVE);

        JsonNode blank =
                assertJsonEnvelope(
                        perform(
                                chatRequest(null, "   ").accept(MediaType.APPLICATION_JSON),
                                active),
                        400,
                        40000);
        assertFieldViolation(blank, "content");

        JsonNode malformed =
                assertJsonEnvelope(
                        perform(
                                chatRequest("abc", "你好").accept(MediaType.APPLICATION_JSON),
                                active),
                        400,
                        40000);
        assertFieldViolation(malformed, "conversationId");

        assertJsonEnvelope(
                perform(
                        chatRequest("999999999999", "你好").accept(MediaType.APPLICATION_JSON),
                        active),
                404,
                40400);
        assertJsonEnvelope(
                perform(chatRequest(null, "你好").accept(MediaType.APPLICATION_JSON), null),
                401,
                40100);
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("最近会话：无会话时 200、code=0、data=null")
    void latestReturnsNullDataWithoutConversation() throws Exception {
        Account active = account(UserStatus.ACTIVE);

        MvcResult result = perform(get("/api/assistant/conversations/latest"), active);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType())
                .contains(MediaType.APPLICATION_JSON_VALUE);
        JsonNode body =
                mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.get("message").asText()).isEqualTo("ok");
        assertThat(keys(body)).isEqualTo(ENVELOPE_KEYS);
        assertThat(body.get("data").isNull()).isTrue();
    }

    @Test
    @DisplayName("最近会话：首轮后返回 user 与 assistant 正序，消息项恰 id/role/content/createdAt 四键")
    void latestReturnsFirstTurnInOrderWithFourKeys() throws Exception {
        Account active = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("你好，", "旅行者");
        String conversationId = startChatAndGetConversationId(active, "你好");

        MvcResult result = perform(get("/api/assistant/conversations/latest"), active);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data =
                mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .get("data");
        assertThat(data.get("id").isTextual()).isTrue();
        assertThat(data.get("id").asText()).isEqualTo(conversationId);
        assertThat(keys(data)).isEqualTo(Set.of("id", "messages"));

        JsonNode messages = data.get("messages");
        assertThat(messages).hasSize(2);

        JsonNode userMessage = messages.get(0);
        assertThat(keys(userMessage)).isEqualTo(MESSAGE_KEYS);
        assertThat(userMessage.get("id").isTextual()).isTrue();
        assertThat(userMessage.get("role").asText()).isEqualTo("user");
        assertThat(userMessage.get("content").asText()).isEqualTo("你好");
        assertThat(userMessage.get("createdAt").isTextual()).isTrue();
        assertThat(userMessage.get("createdAt").asText()).matches(TIMESTAMP_PATTERN);
        assertThat(Instant.parse(userMessage.get("createdAt").asText())).isNotNull();

        JsonNode assistantMessage = messages.get(1);
        assertThat(keys(assistantMessage)).isEqualTo(MESSAGE_KEYS);
        assertThat(assistantMessage.get("id").isTextual()).isTrue();
        assertThat(assistantMessage.get("role").asText()).isEqualTo("assistant");
        assertThat(assistantMessage.get("content").asText()).isEqualTo("你好，旅行者");
        assertThat(assistantMessage.get("createdAt").asText()).matches(TIMESTAMP_PATTERN);
    }

    @Test
    @DisplayName("最近会话只返回调用方自己的会话：他人有会话时 data 为 null")
    void latestIsIsolatedPerUser() throws Exception {
        Account owner = account(UserStatus.ACTIVE);
        Account other = account(UserStatus.ACTIVE);
        gateway.respondWithChunks("仅主人可见");
        startChatAndGetConversationId(owner, "主人消息");

        JsonNode body =
                mapper.readTree(
                        perform(get("/api/assistant/conversations/latest"), other)
                                .getResponse()
                                .getContentAsString(StandardCharsets.UTF_8));

        assertThat(body.get("code").asInt()).isZero();
        assertThat(body.get("data").isNull()).isTrue();
    }

    // ---- 辅助方法 ----

    private record Account(String token, String userId) {}

    private Account account(UserStatus status) {
        int id = USER_IDS.incrementAndGet();
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(id),
                        "assistant-" + id + "@example.com",
                        passwords.hash(PASSWORD),
                        status,
                        USER_CREATED_AT);
        users.save(user);
        return new Account(tokens.issue(user.id()), user.id());
    }

    private MockHttpServletRequestBuilder chatRequest(String conversationId, String content)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("content", content);
        if (conversationId != null) {
            payload.put("conversationId", conversationId);
        }
        return post("/api/assistant/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(payload));
    }

    private MvcResult perform(MockHttpServletRequestBuilder builder, Account account)
            throws Exception {
        if (account != null) {
            builder.cookie(new Cookie(AuthCookies.ACCESS_NAME, account.token()));
        }
        return mockMvc.perform(builder).andReturn();
    }

    /** 建流前错误：状态码、统一 JSON 信封三键、非 SSE 且未启动异步。 */
    private JsonNode assertJsonEnvelope(MvcResult result, int expectedStatus, int expectedCode)
            throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(expectedStatus);
        assertThat(result.getRequest().isAsyncStarted()).as("建流前错误不得建立 SSE").isFalse();
        String contentType = result.getResponse().getContentType();
        assertThat(contentType).as("Content-Type").isNotNull();
        assertThat(contentType).doesNotContain(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(
                        MediaType.parseMediaType(contentType)
                                .isCompatibleWith(MediaType.APPLICATION_JSON))
                .isTrue();
        JsonNode body =
                mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.get("code").asInt()).isEqualTo(expectedCode);
        assertThat(body.get("message").asText()).isNotBlank();
        assertThat(keys(body)).isEqualTo(ENVELOPE_KEYS);
        return body;
    }

    private static void assertFieldViolation(JsonNode body, String field) {
        JsonNode fields = body.at("/data/fields");
        assertThat(fields.isArray()).as("data.fields 应为数组").isTrue();
        boolean found = false;
        for (JsonNode violation : fields) {
            if (field.equals(violation.path("field").asText())) {
                assertThat(violation.path("message").asText()).isNotBlank();
                found = true;
            }
        }
        assertThat(found).as("data.fields 应含 field=" + field).isTrue();
    }

    /** 等待 SSE 流完成并异步派发，返回解析后的全部 JSON 事件帧。 */
    private List<JsonNode> sseEvents(MvcResult started) throws Exception {
        assertThat(started.getRequest().isAsyncStarted()).as("聊天端点应建立异步 SSE 响应").isTrue();
        started.getAsyncResult(10_000L);
        mockMvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn();
        return parseEvents(started.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<JsonNode> parseEvents(String body) throws Exception {
        List<JsonNode> events = new ArrayList<>();
        for (String line : body.split("\r?\n")) {
            if (line.startsWith("data:")) {
                String payload = line.substring("data:".length()).trim();
                if (!payload.isEmpty()) {
                    events.add(mapper.readTree(payload));
                }
            }
        }
        return events;
    }

    private String startChatAndGetConversationId(Account account, String content) throws Exception {
        MvcResult started = perform(chatRequest(null, content), account);
        List<JsonNode> events = sseEvents(started);
        assertThat(events).isNotEmpty();
        assertThat(events.get(0).get("type").asText()).isEqualTo("meta");
        return events.get(0).get("conversationId").asText();
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
