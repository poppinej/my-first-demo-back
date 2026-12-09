package com.learn.app.support;

import com.learn.app.entity.PostCommentEntity;
import com.learn.app.repository.CommentPageResult;
import com.learn.app.repository.PostCommentStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 测试用的进程内 {@link PostCommentStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>刻意复刻真库的两条硬性质：顶层评论的可见条件是「未删除，或仍有未删除回复」（design D8）；回复按发表时间正序内联， 与顶层评论的倒序相反（design D6 /
 * D7）。否则占位规则与 {@code replyCount} 在单测里无从验证。
 */
public class FakeCommentStore implements PostCommentStore {

    private final Map<Long, PostCommentEntity> comments = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;

    public FakeCommentStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Optional<PostCommentEntity> find(long commentId) {
        return Optional.ofNullable(comments.get(commentId));
    }

    @Override
    public void insert(PostCommentEntity comment) {
        Instant now = clock.instant();
        comment.setId(idSequence.incrementAndGet());
        comment.setCreatedAt(now);
        comment.setUpdatedAt(now);
        comment.setDeletedAt(null);
        comment.setVersion(0);
        comments.put(comment.getId(), comment);
    }

    @Override
    public boolean markDeleted(long commentId, Instant deletedAt) {
        PostCommentEntity comment = comments.get(commentId);
        if (comment == null || comment.getDeletedAt() != null) {
            return false;
        }
        comment.setDeletedAt(deletedAt);
        comment.setVersion(comment.getVersion() + 1);
        return true;
    }

    @Override
    public CommentPageResult findThread(long postId, int page, int size) {
        List<PostCommentEntity> roots = new ArrayList<>();
        for (PostCommentEntity comment : comments.values()) {
            if (comment.getPostId() == postId
                    && comment.getParentCommentId() == null
                    && isVisible(comment)) {
                roots.add(comment);
            }
        }
        roots.sort(
                Comparator.comparing(PostCommentEntity::getCreatedAt)
                        .reversed()
                        .thenComparing(PostCommentEntity::getId, Comparator.reverseOrder()));

        long total = roots.size();
        int offset = (page - 1) * size;
        if (offset >= roots.size()) {
            return new CommentPageResult(List.of(), total, Map.of());
        }
        List<PostCommentEntity> items =
                List.copyOf(roots.subList(offset, Math.min(offset + size, roots.size())));
        Map<Long, List<PostCommentEntity>> repliesByRoot = new HashMap<>();
        for (PostCommentEntity root : items) {
            repliesByRoot.put(root.getId(), activeReplies(root.getId()));
        }
        return new CommentPageResult(items, total, repliesByRoot);
    }

    /** 没有未删除回复的已删除顶层评论整体消失，也不计入总数（design D8）。 */
    private boolean isVisible(PostCommentEntity root) {
        return root.getDeletedAt() == null || !activeReplies(root.getId()).isEmpty();
    }

    private List<PostCommentEntity> activeReplies(long rootId) {
        List<PostCommentEntity> replies = new ArrayList<>();
        for (PostCommentEntity comment : comments.values()) {
            if (comment.getParentCommentId() != null
                    && comment.getParentCommentId() == rootId
                    && comment.getDeletedAt() == null) {
                replies.add(comment);
            }
        }
        replies.sort(
                Comparator.comparing(PostCommentEntity::getCreatedAt)
                        .thenComparing(PostCommentEntity::getId));
        return List.copyOf(replies);
    }
}
