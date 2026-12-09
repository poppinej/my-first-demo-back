package com.learn.app.support;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import com.learn.app.repository.PostCursor;
import com.learn.app.repository.PostPageResult;
import com.learn.app.repository.PostQuery;
import com.learn.app.repository.PostStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 测试用的进程内 {@link PostStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>它保留了迁移前 {@code InMemoryPostStore} 的行为，让 {@code PostServiceTest} 继续验证业务口径而不依赖数据库。
 */
public class FakePostStore implements PostStore {

    private final Map<Long, PostEntity> posts = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;

    public FakePostStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public PostEntity insert(PostEntity post) {
        Instant now = clock.instant();
        post.setId(idSequence.incrementAndGet());
        post.setCreatedAt(now);
        post.setUpdatedAt(now);
        post.setDeletedAt(null);
        post.setVersion(0);
        posts.put(post.getId(), post);
        return post;
    }

    @Override
    public Optional<PostEntity> findReadable(long id) {
        return Optional.ofNullable(posts.get(id)).filter(post -> post.getDeletedAt() == null);
    }

    @Override
    public Optional<PostEntity> findByIdIncludingDeleted(long id) {
        return Optional.ofNullable(posts.get(id));
    }

    @Override
    public PostEntity update(PostEntity post) {
        post.setUpdatedAt(clock.instant());
        post.setVersion(post.getVersion() + 1);
        posts.put(post.getId(), post);
        return post;
    }

    @Override
    public boolean markDeleted(long id, Instant deletedAt) {
        PostEntity post = posts.get(id);
        if (post == null || post.getDeletedAt() != null) {
            return false;
        }
        post.setDeletedAt(deletedAt);
        post.setVersion(post.getVersion() + 1);
        return true;
    }

    @Override
    public PostPageResult findPublished(PostQuery query) {
        List<PostEntity> matched = new ArrayList<>();
        for (PostEntity post : posts.values()) {
            if (isListed(post) && (query.tag() == null || post.getTags().contains(query.tag()))) {
                matched.add(post);
            }
        }
        // 本替身不建模投票与评论计数：计数排序退化为最新发布，排序分派由 JpaPostStoreTest 验证。
        matched.sort(
                Comparator.comparing(PostEntity::getPublishedAt)
                        .reversed()
                        .thenComparing(PostEntity::getId));

        long total = matched.size();
        if (query.cursorMode()) {
            List<PostEntity> rest =
                    matched.stream().filter(post -> isAfter(post, query.cursor())).toList();
            boolean hasMore = rest.size() > query.size();
            return new PostPageResult(
                    List.copyOf(rest.subList(0, Math.min(query.size(), rest.size()))),
                    total,
                    hasMore);
        }

        long offset = query.offset();
        if (offset >= matched.size()) {
            return new PostPageResult(List.of(), total, false);
        }
        int end = (int) Math.min(offset + query.size(), matched.size());
        return new PostPageResult(
                List.copyOf(matched.subList((int) offset, end)), total, end < matched.size());
    }

    /** 与真库一致：发布时间更早、或同时间但标识更大，才排在游标之后。 */
    private static boolean isAfter(PostEntity post, PostCursor cursor) {
        int byPublishedAt = post.getPublishedAt().compareTo(cursor.publishedAt());
        return byPublishedAt < 0 || (byPublishedAt == 0 && post.getId() > cursor.id());
    }

    private boolean isListed(PostEntity post) {
        return post.getDeletedAt() == null && post.getStatus() == PostStatus.PUBLISHED;
    }
}
