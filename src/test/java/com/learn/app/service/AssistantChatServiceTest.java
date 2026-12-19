package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.config.AssistantProperties;
import com.learn.app.dto.AssistantConversationResponse;
import com.learn.app.dto.AssistantMessageResponse;
import com.learn.app.dto.AssistantStreamEvent;
import com.learn.app.entity.AssistantConversationEntity;
import com.learn.app.entity.AssistantMessageEntity;
import com.learn.app.entity.AssistantMessageRole;
import com.learn.app.support.FakeAssistantModelGateway;
import com.learn.app.support.FakeAssistantStore;
import com.learn.app.support.FakeKnowledgeRetriever;
import com.learn.app.support.MutableClock;
import com.learn.app.support.RecordingSseEmitter;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * 助手对话服务层验收：建流前校验与归属、流式事件与落库、上下文窗口、失败与取消、最近会话恢复。
 *
 * <p>纯单测：不经过 Spring、HTTP 与数据库；{@link FakeAssistantStore} 复刻 MySQL 的软删、归属与排序口径。
 */
class AssistantChatServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.000Z");
    private static final long USER = 1001L;
    private static final long OTHER_USER = 1002L;

    private MutableClock clock;
    private FakeAssistantStore store;
    private FakeAssistantModelGateway gateway;
    private FakeKnowledgeRetriever retriever;
    private AssistantChatService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        store = new FakeAssistantStore(clock);
        gateway = new FakeAssistantModelGateway();
        retriever = new FakeKnowledgeRetriever();
        service =
                new AssistantChatService(
                        store,
                        gateway,
                        new AssistantProperties("test-key", 20, true, 5, 0.5, 800, 3000),
                        clock,
                        retriever);
    }

    @Test
    @DisplayName("空白消息：400 参数校验失败（field=content），不写库不调用网关")
    void rejectsBlankContent() {
        for (String content : List.of("", "   ", "\n\t ")) {
            expectInvalidParam(USER, null, content, "content");
        }

        assertThat(store.conversationCount()).isZero();
        assertThat(store.messageCount()).isZero();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("trim 后 501 字符：400（field=content），不写库不调用网关")
    void rejectsContentOver500AfterTrim() {
        BusinessException exception =
                expectInvalidParam(USER, null, "  " + "字".repeat(501) + "  ", "content");

        assertThat(exception.getMessage()).isNotBlank();
        assertThat(store.conversationCount()).isZero();
        assertThat(store.messageCount()).isZero();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("trim 后恰好 500 字符：通过校验，落库 trim 后正文，窗口仅含本次用户消息")
    void acceptsContentOfExactly500AfterTrim() {
        String body = "a".repeat(500);

        AssistantChatService.PreparedTurn prepared =
                service.prepareTurn(USER, null, "  " + body + "  ");

        assertThat(store.conversationCount()).isEqualTo(1);
        assertThat(store.messageCount()).isEqualTo(1);
        AssistantConversationEntity conversation = store.conversations().get(0);
        AssistantMessageEntity userMessage = store.messages().get(0);
        assertThat(conversation.getUserId()).isEqualTo(USER);
        assertThat(prepared.conversationId()).isEqualTo(conversation.getId().longValue());
        assertThat(userMessage.getConversationId()).isEqualTo(conversation.getId());
        assertThat(userMessage.getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(userMessage.getContent()).isEqualTo(body);

        List<AssistantPromptMessage> window = prepared.windowMessages();
        assertThat(window).hasSize(1);
        assertThat(window.get(0).role()).isEqualTo(AssistantPromptMessage.Role.USER);
        assertThat(window.get(0).content()).isEqualTo(body);
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("conversationId 非十进制/负号/溢出/空串：400（field=conversationId），不写库不调用网关")
    void rejectsMalformedConversationId() {
        for (String conversationId :
                List.of("abc", "12a", "-1", "+1", "1.5", "", " 12", "9223372036854775808")) {
            expectInvalidParam(USER, conversationId, "你好", "conversationId");
        }

        assertThat(store.conversationCount()).isZero();
        assertThat(store.messageCount()).isZero();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("content 与 conversationId 同时非法：同一错误信封按 content、conversationId 顺序列出两项")
    void reportsBothInvalidContentAndConversationIdInOrder() {
        BusinessException exception =
                catchThrowableOfType(
                        () -> service.prepareTurn(USER, "abc", "   "), BusinessException.class);

        assertThat(exception).isNotNull();
        assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(fieldNames(exception)).containsExactly("content", "conversationId");
        assertThat(store.conversationCount()).isZero();
        assertThat(store.messageCount()).isZero();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("他人会话：404/40400，不泄漏会话内容，不写消息不调用网关")
    void rejectsForeignConversationAsNotFound() {
        AssistantConversationEntity foreign = conversationFor(OTHER_USER, NOW.minusSeconds(60));
        insertMessage(foreign.getId(), AssistantMessageRole.USER, "他人的秘密");
        Instant foreignLastMessageAt = foreign.getLastMessageAt();

        BusinessException exception = expectNotFound(USER, String.valueOf(foreign.getId()), "我想看看");

        assertThat(exception.getMessage()).doesNotContain("他人的秘密");
        assertThat(store.conversationCount()).isEqualTo(1);
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(foreign.getLastMessageAt()).isEqualTo(foreignLastMessageAt);
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("不存在的会话：404/40400，与「他人会话」同形（不区分存在性），不写库不调用网关")
    void rejectsMissingConversationAsNotFound() {
        AssistantConversationEntity foreign = conversationFor(OTHER_USER, NOW.minusSeconds(60));
        insertMessage(foreign.getId(), AssistantMessageRole.USER, "他人的秘密");

        BusinessException foreignError =
                expectNotFound(USER, String.valueOf(foreign.getId()), "你好");
        BusinessException missingError = expectNotFound(USER, "999999", "你好");

        assertThat(missingError.getMessage()).isEqualTo(foreignError.getMessage());
        assertThat(missingError.data()).isNull();
        assertThat(foreignError.data()).isNull();
        assertThat(missingError.errorCode().status().value()).isEqualTo(404);
        assertThat(store.conversationCount()).isEqualTo(1);
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("已软删除的本人会话：视为不存在 404/40400，不写消息不调用网关")
    void rejectsSoftDeletedOwnedConversation() {
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(30));
        store.softDeleteConversation(conversation.getId());

        expectNotFound(USER, String.valueOf(conversation.getId()), "你好");

        assertThat(store.messageCount()).isZero();
        assertThat(gateway.callCount()).isZero();
    }

    @Test
    @DisplayName("新会话：meta 首帧含字符串 conversationId、delta 拼接等于落库助手消息、done 含同一会话与助手 messageId")
    void streamsNewConversationEventsAndPersistsReply() throws Exception {
        gateway.respondWithChunks("你", "好，", "旅行者");

        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "  你好  ");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        assertThat(store.conversationCount()).isEqualTo(1);
        AssistantConversationEntity conversation = store.conversations().get(0);
        assertThat(conversation.getUserId()).isEqualTo(USER);
        assertThat(conversation.getLastMessageAt()).isEqualTo(clock.instant());

        assertThat(store.messageCount()).isEqualTo(2);
        AssistantMessageEntity savedUser = store.messages().get(0);
        AssistantMessageEntity savedAssistant = store.messages().get(1);
        assertThat(savedUser.getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(savedUser.getContent()).isEqualTo("你好");
        assertThat(savedAssistant.getRole()).isEqualTo(AssistantMessageRole.ASSISTANT);
        assertThat(savedAssistant.getContent()).isEqualTo("你好，旅行者");
        assertThat(savedAssistant.getConversationId()).isEqualTo(conversation.getId());

        List<AssistantStreamEvent> events = emitter.events();
        assertThat(events).hasSize(5);
        String expectedConversationId = String.valueOf(conversation.getId());
        AssistantStreamEvent meta = events.get(0);
        assertThat(meta.type()).isEqualTo("meta");
        assertThat(meta.conversationId()).isEqualTo(expectedConversationId);
        assertThat(meta.content()).isNull();
        assertThat(meta.messageId()).isNull();
        assertThat(meta.code()).isNull();
        assertThat(meta.message()).isNull();

        List<AssistantStreamEvent> deltas = events.subList(1, 4);
        assertThat(deltas)
                .allSatisfy(
                        event -> {
                            assertThat(event.type()).isEqualTo("delta");
                            assertThat(event.conversationId()).isNull();
                            assertThat(event.messageId()).isNull();
                            assertThat(event.code()).isNull();
                            assertThat(event.message()).isNull();
                        });
        assertThat(deltas.stream().map(AssistantStreamEvent::content).toList())
                .containsExactly("你", "好，", "旅行者");
        String joinedDeltas =
                String.join("", deltas.stream().map(AssistantStreamEvent::content).toList());
        assertThat(joinedDeltas).isEqualTo(savedAssistant.getContent());

        AssistantStreamEvent done = events.get(4);
        assertThat(done.type()).isEqualTo("done");
        assertThat(done.conversationId()).isEqualTo(expectedConversationId);
        assertThat(done.messageId()).isEqualTo(String.valueOf(savedAssistant.getId()));
        assertThat(done.content()).isNull();
        assertThat(done.code()).isNull();
        assertThat(done.message()).isNull();

        assertThat(emitter.isCompleted()).isTrue();
        assertThat(emitter.error()).isNull();
        assertThat(gateway.callCount()).isEqualTo(1);
        assertThat(prepared.windowMessages())
                .containsExactly(
                        new AssistantPromptMessage(AssistantPromptMessage.Role.USER, "你好"));
        assertThat(gateway.lastRequest())
                .isEqualTo(
                        withSystemPrompt(
                                AssistantPrompts.SYSTEM_PROMPT, prepared.windowMessages()));
        assertThat(store.findRecentMessages(conversation.getId(), 10))
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("你好", "你好，旅行者");
    }

    @Test
    @DisplayName("续接本人会话：meta 与请求一致、不新增会话，窗口按时间正序包含历史与本次消息")
    void continuesOwnedConversationWithoutCreatingAnother() throws Exception {
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(120));
        insertMessage(conversation.getId(), AssistantMessageRole.USER, "早");
        insertMessage(conversation.getId(), AssistantMessageRole.ASSISTANT, "早上好");
        clock.advance(Duration.ofSeconds(30));
        gateway.respondWithChunks("继续", "回答");

        AssistantChatService.PreparedTurn prepared =
                service.prepareTurn(USER, String.valueOf(conversation.getId()), "接着聊");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        assertThat(store.conversationCount()).isEqualTo(1);
        assertThat(prepared.conversationId()).isEqualTo(conversation.getId().longValue());
        List<AssistantStreamEvent> events = emitter.events();
        assertThat(events.get(0).type()).isEqualTo("meta");
        assertThat(events.get(0).conversationId()).isEqualTo(String.valueOf(conversation.getId()));
        assertThat(events.get(events.size() - 1).type()).isEqualTo("done");
        assertThat(conversation.getLastMessageAt()).isEqualTo(clock.instant());
        assertThat(store.findRecentMessages(conversation.getId(), 10))
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("早", "早上好", "接着聊", "继续回答");
        assertThat(gateway.lastRequest())
                .extracting(AssistantPromptMessage::role)
                .containsExactly(
                        AssistantPromptMessage.Role.SYSTEM,
                        AssistantPromptMessage.Role.USER,
                        AssistantPromptMessage.Role.ASSISTANT,
                        AssistantPromptMessage.Role.USER);
        assertThat(gateway.lastRequest())
                .extracting(AssistantPromptMessage::content)
                .containsExactly(AssistantPrompts.SYSTEM_PROMPT, "早", "早上好", "接着聊");
    }

    @Test
    @DisplayName("默认窗口 20：25 条历史 + 第 26 条只送最近 20 条进模型，更早 6 条仍在库")
    void clipsPromptToDefaultWindowOfTwenty() throws Exception {
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(600));
        for (int index = 1; index <= 25; index++) {
            AssistantMessageRole role =
                    index % 2 == 1 ? AssistantMessageRole.USER : AssistantMessageRole.ASSISTANT;
            insertMessage(conversation.getId(), role, "m" + index);
        }
        gateway.respondWithChunks("ok");

        AssistantChatService.PreparedTurn prepared =
                service.prepareTurn(USER, String.valueOf(conversation.getId()), "第26条");
        assertThat(store.findRecentMessages(conversation.getId(), 100))
                .extracting(AssistantMessageEntity::getContent)
                .hasSize(26)
                .contains("m1", "m6");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        List<AssistantPromptMessage> request = gateway.lastRequest();
        assertThat(request).hasSize(21);
        assertThat(request.get(0))
                .isEqualTo(
                        new AssistantPromptMessage(
                                AssistantPromptMessage.Role.SYSTEM,
                                AssistantPrompts.SYSTEM_PROMPT));
        assertThat(request.subList(1, 21))
                .extracting(AssistantPromptMessage::content)
                .containsExactly(
                        "m7", "m8", "m9", "m10", "m11", "m12", "m13", "m14", "m15", "m16", "m17",
                        "m18", "m19", "m20", "m21", "m22", "m23", "m24", "m25", "第26条");
        List<AssistantPromptMessage.Role> expectedRoles = new ArrayList<>();
        for (int index = 7; index <= 25; index++) {
            expectedRoles.add(
                    index % 2 == 1
                            ? AssistantPromptMessage.Role.USER
                            : AssistantPromptMessage.Role.ASSISTANT);
        }
        expectedRoles.add(AssistantPromptMessage.Role.USER);
        assertThat(request.subList(1, 21))
                .extracting(AssistantPromptMessage::role)
                .containsExactlyElementsOf(expectedRoles);
        assertThat(prepared.windowMessages()).isEqualTo(request.subList(1, 21));
        assertThat(store.findRecentMessages(conversation.getId(), 100)).hasSize(27);
    }

    @Test
    @DisplayName("窗口可配置为 5：10 条历史 + 第 11 条只送最近 5 条（含本次用户消息）")
    void clipsPromptToConfiguredWindow() throws Exception {
        AssistantChatService configured =
                new AssistantChatService(
                        store,
                        gateway,
                        new AssistantProperties("test-key", 5, true, 5, 0.5, 800, 3000),
                        clock,
                        retriever);
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(600));
        for (int index = 1; index <= 10; index++) {
            AssistantMessageRole role =
                    index % 2 == 1 ? AssistantMessageRole.USER : AssistantMessageRole.ASSISTANT;
            insertMessage(conversation.getId(), role, "h" + index);
        }
        gateway.respondWithChunks("好");

        AssistantChatService.PreparedTurn prepared =
                configured.prepareTurn(USER, String.valueOf(conversation.getId()), "第11条");
        assertThat(store.findRecentMessages(conversation.getId(), 100)).hasSize(11);
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(configured, prepared, emitter);

        List<AssistantPromptMessage> request = gateway.lastRequest();
        assertThat(request).hasSize(6);
        assertThat(request.get(0))
                .isEqualTo(
                        new AssistantPromptMessage(
                                AssistantPromptMessage.Role.SYSTEM,
                                AssistantPrompts.SYSTEM_PROMPT));
        assertThat(request.subList(1, 6))
                .extracting(AssistantPromptMessage::content)
                .containsExactly("h7", "h8", "h9", "h10", "第11条");
        assertThat(request.subList(1, 6))
                .extracting(AssistantPromptMessage::role)
                .containsExactly(
                        AssistantPromptMessage.Role.USER,
                        AssistantPromptMessage.Role.ASSISTANT,
                        AssistantPromptMessage.Role.USER,
                        AssistantPromptMessage.Role.ASSISTANT,
                        AssistantPromptMessage.Role.USER);
        assertThat(store.findRecentMessages(conversation.getId(), 100)).hasSize(12);
    }

    @Test
    @DisplayName("检索命中：网关首条系统消息含资料块与来源名，窗口组成与顺序不变，落库助手消息不含资料块")
    void injectsKnowledgeIntoSystemPromptWhenRetrieverHits() throws Exception {
        retriever.respondWith(
                new KnowledgeItem(
                        KnowledgeKind.ATTRACTION, "故宫博物院（北京）", "景点：故宫博物院\n开放时间：08:30-17:00"),
                new KnowledgeItem(KnowledgeKind.POST, "北京三日游攻略", "标题：北京三日游攻略\n正文：第一天去故宫"));
        gateway.respondWithChunks("推荐", "故宫博物院");
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(120));
        insertMessage(conversation.getId(), AssistantMessageRole.USER, "早");
        insertMessage(conversation.getId(), AssistantMessageRole.ASSISTANT, "早上好");
        clock.advance(Duration.ofSeconds(30));

        AssistantChatService.PreparedTurn prepared =
                service.prepareTurn(USER, String.valueOf(conversation.getId()), "北京去哪玩");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        List<AssistantPromptMessage> request = gateway.lastRequest();
        AssistantPromptMessage system = request.get(0);
        assertThat(system.role()).isEqualTo(AssistantPromptMessage.Role.SYSTEM);
        assertThat(system.content()).startsWith(AssistantPrompts.SYSTEM_PROMPT + "\n\n");
        assertThat(system.content())
                .contains("【平台知识资料】", "[景点] 故宫博物院（北京）", "景点：故宫博物院", "[帖子] 北京三日游攻略", "正文：第一天去故宫");
        List<AssistantPromptMessage> window = request.subList(1, request.size());
        assertThat(window)
                .extracting(AssistantPromptMessage::role)
                .containsExactly(
                        AssistantPromptMessage.Role.USER,
                        AssistantPromptMessage.Role.ASSISTANT,
                        AssistantPromptMessage.Role.USER);
        assertThat(window)
                .extracting(AssistantPromptMessage::content)
                .containsExactly("早", "早上好", "北京去哪玩");
        assertThat(prepared.windowMessages()).isEqualTo(window);
        assertThat(retriever.calls()).hasSize(1);
        assertThat(retriever.calls().get(0)).isEqualTo(prepared.windowMessages());

        assertThat(store.messageCount()).isEqualTo(4);
        AssistantMessageEntity savedAssistant = store.messages().get(store.messages().size() - 1);
        assertThat(savedAssistant.getRole()).isEqualTo(AssistantMessageRole.ASSISTANT);
        assertThat(savedAssistant.getContent()).isEqualTo("推荐故宫博物院").doesNotContain("【平台知识资料】");
    }

    @Test
    @DisplayName("检索未命中：系统消息等于 SYSTEM_PROMPT，窗口消息按原顺序送入网关")
    void keepsSystemPromptVerbatimWhenRetrieverReturnsNothing() throws Exception {
        gateway.respondWithChunks("你好");
        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        List<AssistantPromptMessage> request = gateway.lastRequest();
        assertThat(request.get(0))
                .isEqualTo(
                        new AssistantPromptMessage(
                                AssistantPromptMessage.Role.SYSTEM,
                                AssistantPrompts.SYSTEM_PROMPT));
        assertThat(request.subList(1, request.size())).isEqualTo(prepared.windowMessages());
        assertThat(request.subList(1, request.size()))
                .containsExactly(
                        new AssistantPromptMessage(AssistantPromptMessage.Role.USER, "你好"));
        assertThat(retriever.calls()).hasSize(1);
    }

    @Test
    @DisplayName("检索抛异常：降级为无资料块仍依次发送 meta/delta/delta/done，落库正常，warn 不含异常消息")
    void degradesToSystemPromptWhenRetrieverFails() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(AssistantChatService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            retriever.failWith(new IllegalStateException("chroma secret-detail"));
            gateway.respondWithChunks("好的", "没问题");

            AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "问个问题");
            RecordingSseEmitter emitter = new RecordingSseEmitter();
            streamAndAwait(service, prepared, emitter);

            assertThat(emitter.events())
                    .extracting(AssistantStreamEvent::type)
                    .containsExactly("meta", "delta", "delta", "done");
            AssistantPromptMessage system = gateway.lastRequest().get(0);
            assertThat(system)
                    .isEqualTo(
                            new AssistantPromptMessage(
                                    AssistantPromptMessage.Role.SYSTEM,
                                    AssistantPrompts.SYSTEM_PROMPT));
            assertThat(system.content()).doesNotContain("【平台知识资料】");
            assertThat(store.messageCount()).isEqualTo(2);
            AssistantMessageEntity savedAssistant =
                    store.messages().get(store.messages().size() - 1);
            assertThat(savedAssistant.getRole()).isEqualTo(AssistantMessageRole.ASSISTANT);
            assertThat(savedAssistant.getContent()).isEqualTo("好的没问题").doesNotContain("【平台知识资料】");
            assertThat(appender.list)
                    .anySatisfy(
                            event -> {
                                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                                assertThat(event.getFormattedMessage())
                                        .contains("IllegalStateException")
                                        .doesNotContain("chroma secret-detail");
                            });
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("网关抛错：meta 后以 error(50300, 受控中文且不含异常细节) 终止，不落库助手消息，用户消息保留")
    void gatewayFailureEndsStreamWithControlledError() throws Exception {
        gateway.failWith(new IllegalStateException("upstream secret token=abc"));

        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        List<AssistantStreamEvent> events = emitter.events();
        assertThat(events).hasSize(2);
        assertThat(events.get(0).type()).isEqualTo("meta");
        assertThat(events.get(0).conversationId())
                .isEqualTo(String.valueOf(prepared.conversationId()));
        AssistantStreamEvent error = events.get(1);
        assertThat(error.type()).isEqualTo("error");
        assertThat(error.code()).isEqualTo(50300);
        assertThat(error.message()).isNotBlank();
        assertThat(error.message()).isEqualTo(ErrorCode.ASSISTANT_UNAVAILABLE.message());
        assertThat(error.message()).containsPattern("[\\u4e00-\\u9fa5]");
        assertThat(error.message())
                .doesNotContain("IllegalStateException", "upstream", "token=abc", "at java.");
        assertThat(error.conversationId()).isNull();
        assertThat(error.content()).isNull();
        assertThat(error.messageId()).isNull();
        assertThat(emitter.isCompleted()).isTrue();
        assertThat(emitter.error()).isNull();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
        assertThat(store.messages().get(0).getContent()).isEqualTo("你好");
    }

    @Test
    @DisplayName("模型输出仅空白：流以 error(50300) 终止，不保存空助手消息，用户消息保留")
    void blankModelOutputEndsStreamWithError() throws Exception {
        gateway.respondWithChunks("   ", "\n");

        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        List<AssistantStreamEvent> events = emitter.events();
        assertThat(events.get(0).type()).isEqualTo("meta");
        AssistantStreamEvent last = events.get(events.size() - 1);
        assertThat(last.type()).isEqualTo("error");
        assertThat(last.code()).isEqualTo(50300);
        assertThat(last.message()).isEqualTo(ErrorCode.ASSISTANT_UNAVAILABLE.message());
        assertThat(events).noneMatch(event -> "done".equals(event.type()));
        assertThat(emitter.isCompleted()).isTrue();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    @Test
    @DisplayName("模型流为空：meta 后直接 error(50300)，不保存助手消息")
    void emptyModelStreamEndsWithError() throws Exception {
        gateway.respondWith(Flux.empty());

        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        assertThat(emitter.events())
                .extracting(AssistantStreamEvent::type)
                .containsExactly("meta", "error");
        AssistantStreamEvent error = emitter.events().get(1);
        assertThat(error.code()).isEqualTo(50300);
        assertThat(error.message()).isEqualTo(ErrorCode.ASSISTANT_UNAVAILABLE.message());
        assertThat(emitter.isCompleted()).isTrue();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    @Test
    @DisplayName("客户端完成断开（onCompletion）：取消模型订阅且不落库未完成助手消息")
    void cancellationOnEmitterCompletionDisposesModelSubscription() throws Exception {
        assertCancellationDisposesModel(RecordingSseEmitter::triggerCompletion);
    }

    @Test
    @DisplayName("客户端连接出错（onError）：取消模型订阅且不落库未完成助手消息")
    void cancellationOnEmitterErrorDisposesModelSubscription() throws Exception {
        assertCancellationDisposesModel(
                emitter -> emitter.triggerError(new IOException("client gone")));
    }

    @Test
    @DisplayName("流超时（onTimeout）：取消模型订阅且不落库未完成助手消息")
    void cancellationOnEmitterTimeoutDisposesModelSubscription() throws Exception {
        assertCancellationDisposesModel(RecordingSseEmitter::triggerTimeout);
    }

    @Test
    @DisplayName("发送 delta 抛 IOException：视为客户端断开，取消模型订阅、只发过 meta、不落库助手消息")
    void sendFailureCancelsModelSubscriptionWithoutPersistingReply() throws Exception {
        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        CountDownLatch cancelled = new CountDownLatch(1);
        gateway.respondWith(sink.asFlux().doOnCancel(cancelled::countDown));
        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        emitter.failOn(event -> "delta".equals(event.type()), new IOException("broken pipe"));

        service.stream(prepared, emitter);
        assertThat(gateway.awaitSubscription(Duration.ofSeconds(5))).isTrue();
        sink.tryEmitNext("部分");

        assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(emitter.events()).extracting(AssistantStreamEvent::type).containsExactly("meta");
        assertThat(emitter.isCompleted()).isFalse();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    @Test
    @DisplayName("meta 帧发送失败（流开始前断开）：不订阅模型、不落库助手消息，用户消息已保留")
    void metaSendFailureSkipsModelCall() {
        gateway.respondWithChunks("不会用到");
        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        emitter.failOn(
                event -> "meta".equals(event.type()), new IllegalStateException("emitter closed"));

        service.stream(prepared, emitter);

        assertThat(retriever.calls()).isEmpty();
        assertThat(gateway.callCount()).isZero();
        assertThat(emitter.events()).isEmpty();
        assertThat(emitter.isCompleted()).isFalse();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    @Test
    @DisplayName("最近会话：用户没有任何会话时返回 null")
    void latestConversationIsNullWithoutConversation() {
        assertThat(service.getLatestConversation(USER)).isNull();
    }

    @Test
    @DisplayName("最近会话：首轮完成后返回 user 与 assistant 两条且正序，id/createdAt 为字符串，只属于本人")
    void latestConversationReturnsFirstTurnInOrder() throws Exception {
        gateway.respondWithChunks("你好，", "旅行者");
        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        AssistantConversationResponse latest = service.getLatestConversation(USER);

        assertThat(latest).isNotNull();
        assertThat(latest.id()).isEqualTo(String.valueOf(prepared.conversationId()));
        assertThat(latest.messages()).hasSize(2);
        AssistantMessageResponse userMessage = latest.messages().get(0);
        AssistantMessageResponse assistantMessage = latest.messages().get(1);
        assertThat(userMessage.role()).isEqualTo("user");
        assertThat(userMessage.content()).isEqualTo("你好");
        assertThat(assistantMessage.role()).isEqualTo("assistant");
        assertThat(assistantMessage.content()).isEqualTo("你好，旅行者");
        assertThat(latest.messages())
                .allSatisfy(
                        message -> {
                            assertThat(message.id()).isNotBlank();
                            assertThat(message.createdAt()).isNotBlank();
                            assertThat(Instant.parse(message.createdAt())).isNotNull();
                        });
        assertThat(service.getLatestConversation(OTHER_USER)).isNull();
    }

    @Test
    @DisplayName("最近会话：60 条消息只返回最近 50 条且时间正序")
    void latestConversationReturnsLatestFiftyInOrder() {
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(300));
        List<String> expectedContents = new ArrayList<>();
        for (int index = 1; index <= 60; index++) {
            AssistantMessageRole role =
                    index % 2 == 1 ? AssistantMessageRole.USER : AssistantMessageRole.ASSISTANT;
            insertMessage(conversation.getId(), role, "m" + index);
            if (index >= 11) {
                expectedContents.add("m" + index);
            }
        }

        AssistantConversationResponse latest = service.getLatestConversation(USER);

        assertThat(latest).isNotNull();
        assertThat(latest.id()).isEqualTo(String.valueOf(conversation.getId()));
        assertThat(latest.messages()).hasSize(50);
        assertThat(latest.messages())
                .extracting(AssistantMessageResponse::content)
                .containsExactlyElementsOf(expectedContents);
        assertThat(latest.messages().get(0).role()).isEqualTo("user");
        assertThat(latest.messages().get(49).role()).isEqualTo("assistant");
    }

    @Test
    @DisplayName("新会话成为最近会话：已有旧会话时再开新会话，最近会话返回新会话及其消息")
    void newConversationBecomesLatest() throws Exception {
        AssistantConversationEntity oldConversation = conversationFor(USER, NOW.minusSeconds(600));
        insertMessage(oldConversation.getId(), AssistantMessageRole.USER, "旧会话");
        clock.advance(Duration.ofSeconds(60));
        gateway.respondWithChunks("新回复");

        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "新会话");
        RecordingSseEmitter emitter = new RecordingSseEmitter();
        streamAndAwait(service, prepared, emitter);

        AssistantConversationResponse latest = service.getLatestConversation(USER);

        assertThat(latest).isNotNull();
        assertThat(latest.id()).isEqualTo(String.valueOf(prepared.conversationId()));
        assertThat(latest.id()).isNotEqualTo(String.valueOf(oldConversation.getId()));
        assertThat(latest.messages())
                .extracting(AssistantMessageResponse::content)
                .containsExactly("新会话", "新回复");
        assertThat(store.conversationCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("最近会话过滤软删除：软删消息不出现在返回里，软删会话视为不存在")
    void latestConversationFiltersSoftDeletedRows() {
        AssistantConversationEntity conversation = conversationFor(USER, NOW.minusSeconds(30));
        AssistantMessageEntity visibleUser =
                insertMessage(conversation.getId(), AssistantMessageRole.USER, "可见");
        AssistantMessageEntity deletedAssistant =
                insertMessage(conversation.getId(), AssistantMessageRole.ASSISTANT, "已删");
        store.softDeleteMessage(deletedAssistant.getId());

        AssistantConversationResponse latest = service.getLatestConversation(USER);

        assertThat(latest).isNotNull();
        assertThat(latest.messages())
                .extracting(AssistantMessageResponse::id)
                .containsExactly(String.valueOf(visibleUser.getId()));

        store.softDeleteConversation(conversation.getId());

        assertThat(service.getLatestConversation(USER)).isNull();
    }

    private void assertCancellationDisposesModel(Consumer<RecordingSseEmitter> trigger)
            throws Exception {
        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        CountDownLatch cancelled = new CountDownLatch(1);
        gateway.respondWith(sink.asFlux().doOnCancel(cancelled::countDown));
        AssistantChatService.PreparedTurn prepared = service.prepareTurn(USER, null, "你好");
        RecordingSseEmitter emitter = new RecordingSseEmitter();

        service.stream(prepared, emitter);
        assertThat(gateway.awaitSubscription(Duration.ofSeconds(5))).isTrue();
        sink.tryEmitNext("部分");
        awaitUntil(() -> emitter.events().stream().anyMatch(event -> "delta".equals(event.type())));

        trigger.accept(emitter);

        assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(emitter.events()).noneMatch(event -> "done".equals(event.type()));
        assertThat(emitter.events()).noneMatch(event -> "error".equals(event.type()));
        assertThat(emitter.isCompleted()).isFalse();
        assertThat(store.messageCount()).isEqualTo(1);
        assertThat(store.messages().get(0).getRole()).isEqualTo(AssistantMessageRole.USER);
    }

    private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("等待条件超时（5 秒）");
            }
            Thread.sleep(10L);
        }
    }

    private static void streamAndAwait(
            AssistantChatService target,
            AssistantChatService.PreparedTurn prepared,
            RecordingSseEmitter emitter)
            throws InterruptedException {
        target.stream(prepared, emitter);
        assertThat(emitter.awaitTermination(Duration.ofSeconds(5))).isTrue();
    }

    private static List<AssistantPromptMessage> withSystemPrompt(
            String systemPrompt, List<AssistantPromptMessage> windowMessages) {
        List<AssistantPromptMessage> messages = new ArrayList<>(windowMessages.size() + 1);
        messages.add(new AssistantPromptMessage(AssistantPromptMessage.Role.SYSTEM, systemPrompt));
        messages.addAll(windowMessages);
        return messages;
    }

    private BusinessException expectInvalidParam(
            long userId, String conversationId, String content, String expectedField) {
        BusinessException exception =
                catchThrowableOfType(
                        () -> service.prepareTurn(userId, conversationId, content),
                        BusinessException.class);

        assertThat(exception).isNotNull();
        assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(exception.getMessage()).isNotBlank();
        assertThat(exception.data()).isInstanceOf(FieldViolationPayload.class);
        List<FieldViolation> fields = ((FieldViolationPayload) exception.data()).fields();
        assertThat(fields)
                .anySatisfy(
                        violation -> {
                            assertThat(violation.field()).isEqualTo(expectedField);
                            assertThat(violation.message()).isNotBlank();
                        });
        return exception;
    }

    private BusinessException expectNotFound(long userId, String conversationId, String content) {
        BusinessException exception =
                catchThrowableOfType(
                        () -> service.prepareTurn(userId, conversationId, content),
                        BusinessException.class);

        assertThat(exception).isNotNull();
        assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(exception.errorCode().code()).isEqualTo(40400);
        assertThat(exception.getMessage()).isEqualTo(ErrorCode.NOT_FOUND.message());
        return exception;
    }

    private static List<String> fieldNames(BusinessException exception) {
        FieldViolationPayload payload = (FieldViolationPayload) exception.data();
        return payload.fields().stream().map(FieldViolation::field).toList();
    }

    private AssistantConversationEntity conversationFor(long userId, Instant lastMessageAt) {
        AssistantConversationEntity conversation = new AssistantConversationEntity();
        conversation.setUserId(userId);
        conversation.setLastMessageAt(lastMessageAt);
        store.insertConversation(conversation);
        return conversation;
    }

    private AssistantMessageEntity insertMessage(
            long conversationId, AssistantMessageRole role, String content) {
        AssistantMessageEntity message = new AssistantMessageEntity();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        store.insertMessage(message);
        return message;
    }
}
