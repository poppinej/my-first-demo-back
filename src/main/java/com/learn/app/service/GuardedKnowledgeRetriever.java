package com.learn.app.service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 检索超时守卫（装饰器）：在 2 线程守护线程池中执行被包装的检索器并限时取结果。
 *
 * <p>异常或超时降级为空列表并记 warn（仅异常类名），不阻断聊天主流程；超时后不取消底层阻塞调用（HTTP 客户端已有连接 2s / 读取 5s 超时约束），返回前 future
 * 已完成时取其结果（design D5）。
 */
public class GuardedKnowledgeRetriever implements KnowledgeRetriever {

    /** 默认检索守卫超时：5 秒。 */
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

    private static final int THREADS = 2;
    private static final Logger log = LoggerFactory.getLogger(GuardedKnowledgeRetriever.class);

    private final KnowledgeRetriever delegate;
    private final Duration timeout;
    private final ExecutorService executor;

    public GuardedKnowledgeRetriever(KnowledgeRetriever delegate) {
        this(delegate, DEFAULT_TIMEOUT);
    }

    /** 包级构造器供单测注入短超时验证降级行为。 */
    GuardedKnowledgeRetriever(KnowledgeRetriever delegate, Duration timeout) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.executor = Executors.newFixedThreadPool(THREADS, daemonFactory());
    }

    @Override
    public List<KnowledgeItem> retrieve(List<AssistantPromptMessage> windowMessages) {
        try {
            CompletableFuture<List<KnowledgeItem>> future =
                    CompletableFuture.supplyAsync(
                            () -> delegate.retrieve(windowMessages), executor);
            List<KnowledgeItem> items =
                    future.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS).join();
            return items == null ? List.of() : items;
        } catch (RuntimeException ex) {
            log.warn("assistant-rag 检索失败，已降级为无知识注入: {}", unwrap(ex).getClass().getSimpleName());
            return List.of();
        }
    }

    /** 关闭守护线程池（容器销毁或测试清理时调用），不等待阻塞中的任务。 */
    public void shutdownNow() {
        executor.shutdownNow();
    }

    private static Throwable unwrap(Throwable ex) {
        Throwable current = ex;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static ThreadFactory daemonFactory() {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread =
                    new Thread(runnable, "assistant-rag-retrieve-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
