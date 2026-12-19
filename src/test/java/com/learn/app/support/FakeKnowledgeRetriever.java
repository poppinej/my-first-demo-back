package com.learn.app.support;

import com.learn.app.service.AssistantPromptMessage;
import com.learn.app.service.KnowledgeItem;
import com.learn.app.service.KnowledgeRetriever;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试用的 {@link KnowledgeRetriever} 替身：可编排返回条目或异常，并记录每次传入的窗口消息。
 *
 * <p>同一实例被多个用例共享时，用例开始前应调用 {@link #reset()} 清空记录与行为。
 */
public class FakeKnowledgeRetriever implements KnowledgeRetriever {

    private List<KnowledgeItem> items = List.of();
    private RuntimeException failure;
    private final List<List<AssistantPromptMessage>> calls = new ArrayList<>();

    /** 清空调用记录与行为，回到初始状态。 */
    public void reset() {
        items = List.of();
        failure = null;
        calls.clear();
    }

    /** 编排 {@link #retrieve} 的返回值。 */
    public void respondWith(KnowledgeItem... items) {
        this.items = List.of(items);
    }

    /** 让之后的检索以指定异常失败；传 {@code null} 取消。 */
    public void failWith(RuntimeException failure) {
        this.failure = failure;
    }

    /** 每次检索的窗口消息入参快照（按调用顺序）。 */
    public List<List<AssistantPromptMessage>> calls() {
        return List.copyOf(calls);
    }

    @Override
    public List<KnowledgeItem> retrieve(List<AssistantPromptMessage> windowMessages) {
        calls.add(List.copyOf(windowMessages));
        if (failure != null) {
            throw failure;
        }
        return items;
    }
}
