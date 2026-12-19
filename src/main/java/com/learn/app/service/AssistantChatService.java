package com.learn.app.service;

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
import com.learn.app.repository.AssistantStore;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.scheduler.Schedulers;

/**
 * 助手对话服务：建流前同步准备（校验、归属、落库用户消息与窗口组装）、流式回复编排与最近会话恢复。
 *
 * <p>建流前失败抛 {@link BusinessException} 走统一 JSON 错误信封；流内失败以 SSE {@code error} 帧收尾且不落库助手消息。
 */
@Service
public class AssistantChatService {

    /** SSE 流超时（毫秒）：固定常量，不提供配置项。 */
    public static final long STREAM_TIMEOUT_MS = 120_000L;

    static final int MAX_CONTENT_LENGTH = 500;
    static final int LATEST_MESSAGE_LIMIT = 50;

    private static final Logger log = LoggerFactory.getLogger(AssistantChatService.class);
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final AssistantStore store;
    private final AssistantModelGateway gateway;
    private final AssistantProperties properties;
    private final Clock clock;
    private final KnowledgeRetriever retriever;

    public AssistantChatService(
            AssistantStore store,
            AssistantModelGateway gateway,
            AssistantProperties properties,
            Clock clock,
            KnowledgeRetriever retriever) {
        this.store = store;
        this.gateway = gateway;
        this.properties = properties;
        this.clock = clock;
        this.retriever = retriever;
    }

    /**
     * 一次已通过建流前校验与落库的对话轮次。
     *
     * @param userId 调用方用户标识（流完成后落库助手回复与更新会话活跃时间时需要）
     * @param conversationId 本轮所属会话标识
     * @param windowMessages 窗口消息正序（不含系统提示词）；发送时由 {@link AssistantChatService#stream} 检索资料并组装系统提示词
     */
    public record PreparedTurn(
            long userId, long conversationId, List<AssistantPromptMessage> windowMessages) {

        public PreparedTurn {
            windowMessages = List.copyOf(windowMessages);
        }
    }

    /**
     * 建流前同步准备（单事务）：校验请求、确认会话归属、按需新建会话、落库用户消息、更新会话活跃时间并读取窗口消息（不含系统提示词）。
     *
     * <p>校验或归属失败时不写任何数据、不调用模型。
     */
    @Transactional
    public PreparedTurn prepareTurn(long userId, String conversationId, String content) {
        String normalizedContent = content == null ? "" : content.trim();
        List<FieldViolation> violations = new ArrayList<>();
        if (normalizedContent.isEmpty()) {
            violations.add(new FieldViolation("content", "消息不能为空"));
        } else if (normalizedContent.codePointCount(0, normalizedContent.length())
                > MAX_CONTENT_LENGTH) {
            violations.add(new FieldViolation("content", "消息最多 500 个字符"));
        }

        Long requestedConversationId = null;
        if (conversationId != null) {
            String violation = conversationIdViolation(conversationId);
            if (violation != null) {
                violations.add(new FieldViolation("conversationId", violation));
            } else {
                requestedConversationId = Long.parseLong(conversationId);
            }
        }

        if (!violations.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.INVALID_PARAM, "参数校验失败", new FieldViolationPayload(violations));
        }

        Instant now = clock.instant();
        long resolvedConversationId;
        if (requestedConversationId != null) {
            AssistantConversationEntity conversation =
                    store.findOwnedConversation(requestedConversationId, userId)
                            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            resolvedConversationId = conversation.getId();
        } else {
            AssistantConversationEntity conversation = new AssistantConversationEntity();
            conversation.setUserId(userId);
            conversation.setLastMessageAt(now);
            store.insertConversation(conversation);
            resolvedConversationId = conversation.getId();
        }

        AssistantMessageEntity userMessage = new AssistantMessageEntity();
        userMessage.setConversationId(resolvedConversationId);
        userMessage.setRole(AssistantMessageRole.USER);
        userMessage.setContent(normalizedContent);
        store.insertMessage(userMessage);
        store.touchConversation(resolvedConversationId, userId, now);

        List<AssistantMessageEntity> recentMessages =
                store.findRecentMessages(resolvedConversationId, properties.contextWindowSize());
        List<AssistantPromptMessage> windowMessages = new ArrayList<>(recentMessages.size());
        for (AssistantMessageEntity message : recentMessages) {
            windowMessages.add(
                    new AssistantPromptMessage(
                            toPromptRole(message.getRole()), message.getContent()));
        }
        return new PreparedTurn(userId, resolvedConversationId, windowMessages);
    }

    /**
     * 按 prepared 发起模型流并把事件写入 emitter。
     *
     * <p>事件顺序：{@code meta} → 非空 {@code delta} → 正常完成时先落库助手消息再发 {@code done}；失败或空白输出发 {@code
     * error}。取消、超时或发送异常时取消模型订阅且不落库助手消息。
     *
     * <p>{@code meta} 发送成功后做知识检索（失败降级为无资料块并 warn），再以 {@code [systemPromptWithKnowledge] +
     * windowMessages} 调用网关；资料块不落库。
     */
    public void stream(PreparedTurn prepared, SseEmitter emitter) {
        AtomicBoolean terminated = new AtomicBoolean(false);
        AtomicReference<Disposable> subscription = new AtomicReference<>();
        Runnable cancel =
                () -> {
                    terminated.set(true);
                    Disposable current = subscription.get();
                    if (current != null) {
                        current.dispose();
                    }
                };
        emitter.onCompletion(cancel);
        emitter.onError(failure -> cancel.run());
        emitter.onTimeout(cancel);

        if (!sendEvent(
                emitter, AssistantStreamEvent.meta(String.valueOf(prepared.conversationId())))) {
            cancel.run();
            return;
        }

        StringBuilder accumulated = new StringBuilder();
        Disposable disposable =
                gateway.stream(assemblePromptMessages(prepared))
                        .publishOn(Schedulers.boundedElastic())
                        .subscribe(
                                chunk -> {
                                    if (terminated.get() || chunk == null || chunk.isEmpty()) {
                                        return;
                                    }
                                    accumulated.append(chunk);
                                    if (!sendEvent(emitter, AssistantStreamEvent.delta(chunk))) {
                                        cancel.run();
                                    }
                                },
                                failure -> {
                                    if (!terminated.compareAndSet(false, true)) {
                                        return;
                                    }
                                    log.warn(
                                            "助手模型流失败，conversationId={}，返回受控错误",
                                            prepared.conversationId());
                                    finishWithError(emitter);
                                },
                                () -> {
                                    if (!terminated.compareAndSet(false, true)) {
                                        return;
                                    }
                                    completeTurn(prepared, accumulated, emitter);
                                });
        subscription.set(disposable);
        if (terminated.get()) {
            disposable.dispose();
        }
    }

    private List<AssistantPromptMessage> assemblePromptMessages(PreparedTurn prepared) {
        List<KnowledgeItem> knowledge;
        try {
            knowledge = retriever.retrieve(prepared.windowMessages());
        } catch (RuntimeException ex) {
            log.warn(
                    "assistant-rag 检索失败，已降级为无知识注入: conversationId={}, error={}",
                    prepared.conversationId(),
                    ex.getClass().getSimpleName());
            knowledge = List.of();
        }
        List<AssistantPromptMessage> messages =
                new ArrayList<>(prepared.windowMessages().size() + 1);
        messages.add(
                new AssistantPromptMessage(
                        AssistantPromptMessage.Role.SYSTEM,
                        AssistantPrompts.systemPromptWithKnowledge(knowledge)));
        messages.addAll(prepared.windowMessages());
        return messages;
    }

    private void completeTurn(
            PreparedTurn prepared, StringBuilder accumulated, SseEmitter emitter) {
        String replyText = accumulated.toString();
        if (replyText.isBlank()) {
            finishWithError(emitter);
            return;
        }
        AssistantMessageEntity reply = new AssistantMessageEntity();
        reply.setConversationId(prepared.conversationId());
        reply.setRole(AssistantMessageRole.ASSISTANT);
        reply.setContent(replyText);
        try {
            store.saveAssistantReply(
                    prepared.conversationId(), prepared.userId(), reply, clock.instant());
        } catch (RuntimeException persistenceFailure) {
            log.warn("助手回复落库失败，conversationId={}，返回受控错误", prepared.conversationId());
            finishWithError(emitter);
            return;
        }
        boolean delivered =
                sendEvent(
                        emitter,
                        AssistantStreamEvent.done(
                                String.valueOf(prepared.conversationId()),
                                String.valueOf(reply.getId())));
        if (delivered) {
            completeQuietly(emitter);
        }
    }

    /** 查询调用方最近活跃会话及其最近 50 条消息；无会话返回 {@code null}。 */
    @Transactional(readOnly = true)
    public AssistantConversationResponse getLatestConversation(long userId) {
        Optional<AssistantConversationEntity> latest = store.findLatestConversation(userId);
        if (latest.isEmpty()) {
            return null;
        }
        long conversationId = latest.get().getId();
        List<AssistantMessageResponse> messages =
                store.findRecentMessages(conversationId, LATEST_MESSAGE_LIMIT).stream()
                        .map(
                                message ->
                                        new AssistantMessageResponse(
                                                String.valueOf(message.getId()),
                                                message.getRole().code(),
                                                message.getContent(),
                                                TIMESTAMP.format(message.getCreatedAt())))
                        .toList();
        return new AssistantConversationResponse(String.valueOf(conversationId), messages);
    }

    private static boolean sendEvent(SseEmitter emitter, AssistantStreamEvent event) {
        try {
            emitter.send(SseEmitter.event().data(event, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException failure) {
            return false;
        }
    }

    private static void finishWithError(SseEmitter emitter) {
        sendEvent(
                emitter,
                AssistantStreamEvent.error(
                        ErrorCode.ASSISTANT_UNAVAILABLE.code(),
                        ErrorCode.ASSISTANT_UNAVAILABLE.message()));
        completeQuietly(emitter);
    }

    private static void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (IllegalStateException alreadyClosed) {
            // 客户端已断开或流已被终止：完成信号无需再传递
        }
    }

    private static String conversationIdViolation(String raw) {
        if (raw.isEmpty()) {
            return "会话标识不能为空";
        }
        for (int index = 0; index < raw.length(); index++) {
            char current = raw.charAt(index);
            if (current < '0' || current > '9') {
                return "会话标识必须是十进制数字";
            }
        }
        try {
            Long.parseLong(raw);
        } catch (NumberFormatException overflow) {
            return "会话标识超出范围";
        }
        return null;
    }

    private static AssistantPromptMessage.Role toPromptRole(AssistantMessageRole role) {
        return role == AssistantMessageRole.ASSISTANT
                ? AssistantPromptMessage.Role.ASSISTANT
                : AssistantPromptMessage.Role.USER;
    }
}
