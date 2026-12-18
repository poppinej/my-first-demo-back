package com.learn.app.support;

import com.learn.app.service.AssistantModelGateway;
import com.learn.app.service.AssistantPromptMessage;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 测试用的 {@link AssistantModelGateway} 替身：记录每次收到的完整提示词，返回值由用例编排。
 *
 * <p>默认返回空流。同一实例被多个用例共享时，用例开始前应调用 {@link #reset()} 清空记录与行为。
 */
public class FakeAssistantModelGateway implements AssistantModelGateway {

    private final List<List<AssistantPromptMessage>> requests = new CopyOnWriteArrayList<>();
    private volatile Function<List<AssistantPromptMessage>, Flux<String>> responder =
            messages -> Flux.empty();
    private volatile CountDownLatch subscribed;

    /** 清空已记录的请求与行为，回到「返回空流」的初始状态。 */
    public void reset() {
        requests.clear();
        responder = messages -> Flux.empty();
        subscribed = null;
    }

    /** 让每次调用依次返回给定的增量文本。 */
    public void respondWithChunks(String... chunks) {
        responder = messages -> Flux.fromArray(chunks);
    }

    /** 直接指定返回流：可用于空流、错误流或测试可控的 {@code Sinks}。 */
    public void respondWith(Flux<String> response) {
        responder = messages -> response;
    }

    /** 按输入消息动态决定返回流。 */
    public void respondWith(Function<List<AssistantPromptMessage>, Flux<String>> responder) {
        this.responder = responder;
    }

    /** 让每次调用以上游异常失败。 */
    public void failWith(Throwable failure) {
        responder = messages -> Flux.error(failure);
    }

    @Override
    public Flux<String> stream(List<AssistantPromptMessage> messages) {
        requests.add(List.copyOf(messages));
        Function<List<AssistantPromptMessage>, Flux<String>> current = responder;
        CountDownLatch latch = new CountDownLatch(1);
        subscribed = latch;
        return current.apply(messages).doOnSubscribe(subscription -> latch.countDown());
    }

    public int callCount() {
        return requests.size();
    }

    public List<List<AssistantPromptMessage>> requests() {
        return List.copyOf(requests);
    }

    /** 最近一次调用收到的完整提示词；从未调用时为 {@code null}。 */
    public List<AssistantPromptMessage> lastRequest() {
        return requests.isEmpty() ? null : requests.get(requests.size() - 1);
    }

    /** 等待最近一次返回流被订阅；未发起调用或超时返回 {@code false}。 */
    public boolean awaitSubscription(Duration timeout) throws InterruptedException {
        CountDownLatch latch = subscribed;
        return latch != null && latch.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }
}
