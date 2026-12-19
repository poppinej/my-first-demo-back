package com.learn.app.support;

import com.learn.app.service.KnowledgeIndexer;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试用的 {@link KnowledgeIndexer} 替身：记录被刷新的帖子 id 与 reconcile 次数，可编排抛异常。
 *
 * <p>同一实例被多个用例共享时，用例开始前应调用 {@link #reset()} 清空记录与行为。
 */
public class FakeKnowledgeIndexer implements KnowledgeIndexer {

    private final List<Long> refreshedPostIds = new ArrayList<>();
    private int reconcileCount;
    private RuntimeException failure;

    /** 清空已记录调用与失败行为，回到初始状态。 */
    public void reset() {
        refreshedPostIds.clear();
        reconcileCount = 0;
        failure = null;
    }

    /** 让之后的调用以指定异常失败；传 {@code null} 取消。 */
    public void failWith(RuntimeException failure) {
        this.failure = failure;
    }

    @Override
    public void reconcile() {
        if (failure != null) {
            throw failure;
        }
        reconcileCount++;
    }

    @Override
    public void refreshPost(long postId) {
        if (failure != null) {
            throw failure;
        }
        refreshedPostIds.add(postId);
    }

    /** 按调用顺序记录被刷新的帖子 id（仅成功调用）。 */
    public List<Long> refreshedPostIds() {
        return List.copyOf(refreshedPostIds);
    }

    public int reconcileCount() {
        return reconcileCount;
    }
}
