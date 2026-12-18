package com.learn.app.support;

import com.learn.app.dto.AssistantStreamEvent;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 测试用的 {@link SseEmitter}：截获发送的 {@link AssistantStreamEvent}，记录完成状态并支持手工触发客户端回调。
 *
 * <p>不连接真实的 Servlet 响应：{@link #send(SseEventBuilder)} 只解包事件对象并记录；{@link #complete()} 记录终止并释放 {@link
 * #awaitTermination(Duration)}。
 */
public class RecordingSseEmitter extends SseEmitter {

    private final List<AssistantStreamEvent> events = new ArrayList<>();
    private final CountDownLatch terminated = new CountDownLatch(1);
    private final AtomicBoolean completed = new AtomicBoolean(false);
    private final AtomicReference<Throwable> error = new AtomicReference<>();
    private final List<Runnable> completionCallbacks = new CopyOnWriteArrayList<>();
    private final List<Runnable> timeoutCallbacks = new CopyOnWriteArrayList<>();
    private final List<Consumer<Throwable>> errorCallbacks = new CopyOnWriteArrayList<>();
    private volatile Predicate<AssistantStreamEvent> failurePredicate = event -> false;
    private volatile Exception sendFailure;

    /** 在第一次满足条件的事件发送时抛出指定异常，模拟客户端断开后的写失败。 */
    public void failOn(Predicate<AssistantStreamEvent> predicate, Exception failure) {
        this.failurePredicate = predicate;
        this.sendFailure = failure;
    }

    @Override
    public void send(SseEventBuilder builder) throws IOException {
        List<AssistantStreamEvent> eventsToRecord = new ArrayList<>();
        for (DataWithMediaType item : builder.build()) {
            if (item.getData() instanceof AssistantStreamEvent event) {
                if (failurePredicate.test(event)) {
                    Exception failure = sendFailure;
                    if (failure instanceof IOException io) {
                        throw io;
                    }
                    if (failure instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IOException("模拟发送失败", failure);
                }
                eventsToRecord.add(event);
            }
        }
        synchronized (this) {
            events.addAll(eventsToRecord);
        }
    }

    @Override
    public void complete() {
        completed.set(true);
        terminated.countDown();
    }

    @Override
    public void completeWithError(Throwable failure) {
        error.set(failure);
        completed.set(true);
        terminated.countDown();
    }

    @Override
    public void onCompletion(Runnable callback) {
        completionCallbacks.add(callback);
    }

    @Override
    public void onTimeout(Runnable callback) {
        timeoutCallbacks.add(callback);
    }

    @Override
    public void onError(Consumer<Throwable> callback) {
        errorCallbacks.add(callback);
    }

    /** 手工触发容器完成回调（客户端正常/异常关闭连接）。 */
    public void triggerCompletion() {
        completionCallbacks.forEach(Runnable::run);
    }

    /** 手工触发容器超时回调。 */
    public void triggerTimeout() {
        timeoutCallbacks.forEach(Runnable::run);
    }

    /** 手工触发容器错误回调（客户端连接出错）。 */
    public void triggerError(Throwable failure) {
        errorCallbacks.forEach(callback -> callback.accept(failure));
    }

    public synchronized List<AssistantStreamEvent> events() {
        return List.copyOf(events);
    }

    public boolean isCompleted() {
        return completed.get();
    }

    public Throwable error() {
        return error.get();
    }

    /** 等待 service 调用 {@link #complete()}（或 {@link #completeWithError(Throwable)}）。 */
    public boolean awaitTermination(Duration timeout) throws InterruptedException {
        return terminated.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }
}
