package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** 验收检索超时守卫：正常委托、守护线程执行、异常与超时降级为空列表并记 warn。 */
class GuardedKnowledgeRetrieverTest {

    private GuardedKnowledgeRetriever guarded;

    @AfterEach
    void tearDown() {
        if (guarded != null) {
            guarded.shutdownNow();
        }
    }

    @Test
    @DisplayName("正常时委托被包装检索器并返回其结果")
    void delegatesAndReturnsItems() {
        List<KnowledgeItem> expected =
                List.of(new KnowledgeItem(KnowledgeKind.ATTRACTION, "故宫博物院", "正文"));
        guarded = new GuardedKnowledgeRetriever(messages -> expected, Duration.ofSeconds(1));

        List<KnowledgeItem> items = guarded.retrieve(List.of(user("查询")));

        assertThat(items).isEqualTo(expected);
    }

    @Test
    @DisplayName("被包装检索器在守护线程执行")
    void runsDelegateOnDaemonThread() {
        AtomicBoolean daemon = new AtomicBoolean();
        guarded =
                new GuardedKnowledgeRetriever(
                        messages -> {
                            daemon.set(Thread.currentThread().isDaemon());
                            return List.of();
                        },
                        Duration.ofSeconds(1));

        guarded.retrieve(List.of(user("查询")));

        assertThat(daemon).isTrue();
    }

    @Test
    @DisplayName("被包装检索器抛异常时返回空列表并记 warn")
    void returnsEmptyAndLogsWarnWhenDelegateFails() {
        guarded =
                new GuardedKnowledgeRetriever(
                        messages -> {
                            throw new IllegalStateException("secret-detail");
                        },
                        Duration.ofSeconds(1));
        Logger logger = (Logger) LoggerFactory.getLogger(GuardedKnowledgeRetriever.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        List<KnowledgeItem> items;
        try {
            items = guarded.retrieve(List.of(user("查询")));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(items).isEmpty();
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .isEqualTo("assistant-rag 检索失败，已降级为无知识注入: IllegalStateException")
                .doesNotContain("secret-detail");
    }

    @Test
    @DisplayName("超过注入的短超时返回空列表并记 warn")
    void returnsEmptyAndLogsWarnWhenDelegateExceedsTimeout() {
        CountDownLatch release = new CountDownLatch(1);
        guarded =
                new GuardedKnowledgeRetriever(
                        messages -> {
                            try {
                                release.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                            }
                            return List.of(
                                    new KnowledgeItem(KnowledgeKind.ATTRACTION, "迟到", "不该返回"));
                        },
                        Duration.ofMillis(50));
        Logger logger = (Logger) LoggerFactory.getLogger(GuardedKnowledgeRetriever.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        List<KnowledgeItem> items;
        try {
            items = guarded.retrieve(List.of(user("查询")));
        } finally {
            logger.detachAppender(appender);
            release.countDown();
        }

        assertThat(items).isEmpty();
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .startsWith("assistant-rag 检索失败，已降级为无知识注入")
                .contains("TimeoutException");
    }

    private static AssistantPromptMessage user(String content) {
        return new AssistantPromptMessage(AssistantPromptMessage.Role.USER, content);
    }
}
