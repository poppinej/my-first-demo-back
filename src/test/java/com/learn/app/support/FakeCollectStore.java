package com.learn.app.support;

import com.learn.app.entity.PostCollectEntity;
import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import com.learn.app.repository.PostCollectStore;
import com.learn.app.repository.PostPageResult;
import com.learn.app.repository.PostStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 测试用的进程内 {@link PostCollectStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>刻意复刻真库的两条硬性质：同一 {@code (postId, userId)} 只有一条记录，重复插入抛 {@link
 * DataIntegrityViolationException}；"我的收藏"只回表可见的已发布帖子，其余既不出现也不计入总数。 否则
 * D14「撞唯一键按已存在处理」与「撤回草稿不出现、重新发布后回归」在单测里无从验证。
 */
public class FakeCollectStore implements PostCollectStore {

    private final Map<String, PostCollectEntity> collects = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;
    private final PostStore posts;

    /** 置为 true 时，下一次 {@link #insert} 会先落行再抛冲突，模拟并发下另一个线程已抢先提交。 */
    private boolean conflictOnNextInsert;

    public FakeCollectStore(Clock clock, PostStore posts) {
        this.clock = clock;
        this.posts = posts;
    }

    /** 让下一次插入表现得像并发输家：数据已存在，本次插入撞唯一键。 */
    public void conflictOnNextInsert() {
        this.conflictOnNextInsert = true;
    }

    @Override
    public Optional<PostCollectEntity> find(long postId, long userId) {
        return Optional.ofNullable(collects.get(key(postId, userId)));
    }

    @Override
    public void insert(PostCollectEntity collect) {
        collect.setId(idSequence.incrementAndGet());
        collect.setCreatedAt(clock.instant());
        collect.setUpdatedAt(clock.instant());
        collect.setVersion(0);

        boolean conflict = conflictOnNextInsert;
        conflictOnNextInsert = false;
        PostCollectEntity previous =
                collects.putIfAbsent(key(collect.getPostId(), collect.getUserId()), collect);
        if (conflict || previous != null) {
            throw new DataIntegrityViolationException("Duplicate entry for post_collects");
        }
    }

    @Override
    public boolean delete(long postId, long userId) {
        return collects.remove(key(postId, userId)) != null;
    }

    @Override
    public long count(long postId) {
        return collects.values().stream().filter(collect -> collect.getPostId() == postId).count();
    }

    @Override
    public PostPageResult findMine(long userId, int page, int size) {
        List<PostCollectEntity> mine = new ArrayList<>();
        for (PostCollectEntity collect : collects.values()) {
            if (collect.getUserId() == userId && isListed(collect.getPostId())) {
                mine.add(collect);
            }
        }
        mine.sort(
                Comparator.comparing(PostCollectEntity::getCreatedAt)
                        .reversed()
                        .thenComparing(PostCollectEntity::getId, Comparator.reverseOrder()));

        long total = mine.size();
        int offset = (page - 1) * size;
        if (offset >= mine.size()) {
            return new PostPageResult(List.of(), total, false);
        }
        int end = Math.min(offset + size, mine.size());
        List<PostEntity> items = new ArrayList<>();
        for (PostCollectEntity collect : mine.subList(offset, end)) {
            posts.findReadable(collect.getPostId()).ifPresent(items::add);
        }
        return new PostPageResult(List.copyOf(items), total, end < mine.size());
    }

    private boolean isListed(long postId) {
        return posts.findReadable(postId)
                .map(post -> post.getStatus() == PostStatus.PUBLISHED)
                .orElse(false);
    }

    private static String key(long postId, long userId) {
        return postId + ":" + userId;
    }
}
