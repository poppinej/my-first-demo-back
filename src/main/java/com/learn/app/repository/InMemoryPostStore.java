package com.learn.app.repository;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/**
 * 帖子的进程内实现，作为 MySQL 迁移前的过渡存储（见 design D9 / D10 与 spec「存储为进程内过渡实现」）。
 *
 * <p>标识生成与时间写入只发生在这里：service 不生成标识，也不写 {@code createdAt} / {@code updatedAt}。 迁移到 MySQL
 * 时替换本类即可，接口签名保持不变。
 *
 * <p>写入路径（分配标识 + 落表）在一个方法内完成；读取容忍弱一致。
 */
@Repository
public class InMemoryPostStore implements PostStore {

    private final Map<Long, PostEntity> posts = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;

    public InMemoryPostStore(Clock clock) {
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
    public PostPageResult findPublished(int page, int size, @Nullable String tag) {
        List<PostEntity> matched = new ArrayList<>();
        for (PostEntity post : posts.values()) {
            if (isListed(post) && (tag == null || post.getTags().contains(tag))) {
                matched.add(post);
            }
        }
        matched.sort(
                Comparator.comparing(PostEntity::getPublishedAt)
                        .reversed()
                        .thenComparing(PostEntity::getId));

        long total = matched.size();
        int offset = (page - 1) * size;
        if (offset >= matched.size()) {
            return new PostPageResult(List.of(), total);
        }
        int end = Math.min(offset + size, matched.size());
        return new PostPageResult(List.copyOf(matched.subList(offset, end)), total);
    }

    private boolean isListed(PostEntity post) {
        return post.getDeletedAt() == null && post.getStatus() == PostStatus.PUBLISHED;
    }
}
