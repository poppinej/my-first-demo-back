package com.learn.app.service;

import com.learn.app.dto.PostPageResponse;
import com.learn.app.entity.PostCollectEntity;
import com.learn.app.repository.PostCollectStore;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 收藏业务层：承担 toggle 语义、唯一键冲突处理与「我的收藏」分页。
 *
 * <p>帖子可见性一律委托 {@link PostService#requireInteractable}，不另写一份（design D9）。
 */
@Service
public class CollectService {

    private final PostCollectStore collects;
    private final PostService posts;

    public CollectService(PostCollectStore collects, PostService posts) {
        this.collects = collects;
        this.posts = posts;
    }

    /** 提交一次收藏：未收藏则建立，已收藏则取消，返回该帖子的收藏数与调用方当前状态。 */
    public CollectTally collect(long postId, long userId) {
        posts.requireInteractable(postId, userId);

        Optional<PostCollectEntity> existing = collects.find(postId, userId);
        if (existing.isEmpty()) {
            insertUnlessRaced(postId, userId);
        } else {
            collects.delete(postId, userId);
        }
        return tally(postId, userId);
    }

    /** 当前收藏数与调用方是否已收藏。 */
    public CollectTally tally(long postId, long userId) {
        return new CollectTally(collects.count(postId), collects.find(postId, userId).isPresent());
    }

    /** 「我的收藏」：只按账号标识取，不接受调用方指定他人；已删与草稿帖子由 store 过滤（design D12）。 */
    public PostPageResponse mine(long userId, int page, int size) {
        return posts.toPage(collects.findMine(userId, page, size), page, size);
    }

    private void insertUnlessRaced(long postId, long userId) {
        PostCollectEntity collect = new PostCollectEntity();
        collect.setPostId(postId);
        collect.setUserId(userId);
        try {
            collects.insert(collect);
        } catch (DataIntegrityViolationException raced) {
            // 约定行为，不是错误：并发下由先到者决定该收藏，本次请求只回报当前状态（design D14）。
        }
    }

    public record CollectTally(long collectCount, boolean userCollected) {}
}
