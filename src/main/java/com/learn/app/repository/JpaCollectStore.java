package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.PostCollectEntity;
import com.learn.app.entity.PostEntity;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 收藏的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>{@code id} 由 {@link SnowflakeIdGenerator} 生成（不用 {@code AUTO_INCREMENT}），时间列由数据库写入、实体侧只回读。
 *
 * <p>「我的收藏」先取 id 再回表：分页顺序由收藏行的 {@code created_at DESC} 决定，回表时用 id 映射保持这个顺序。
 */
@Repository
public class JpaCollectStore implements PostCollectStore {

    private final PostCollectJpaRepository collects;
    private final PostJpaRepository posts;
    private final SnowflakeIdGenerator idGenerator;

    public JpaCollectStore(
            PostCollectJpaRepository collects,
            PostJpaRepository posts,
            SnowflakeIdGenerator idGenerator) {
        this.collects = collects;
        this.posts = posts;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PostCollectEntity> find(long postId, long userId) {
        return collects.findActive(postId, userId);
    }

    @Override
    @Transactional
    public void insert(PostCollectEntity collect) {
        collect.setId(idGenerator.nextId());
        collect.setDeletedAt(null);
        collect.setVersion(0);
        collects.saveAndFlush(collect);
    }

    @Override
    @Transactional
    public boolean delete(long postId, long userId) {
        return collects.deleteByOwner(postId, userId) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(long postId) {
        return collects.countActive(postId);
    }

    @Override
    @Transactional(readOnly = true)
    public PostPageResult findMine(long userId, int page, int size) {
        long total = collects.countMine(userId);
        long offset = Math.max(0L, ((long) page - 1) * size);
        if (total == 0 || offset >= total) {
            return new PostPageResult(List.of(), total, false);
        }

        List<Long> ids = collects.findMineIds(userId, size, offset);
        Map<Long, PostEntity> byId =
                posts.findAllById(ids).stream()
                        .collect(Collectors.toMap(PostEntity::getId, Function.identity()));
        List<PostEntity> items = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        return new PostPageResult(items, total, offset + ids.size() < total);
    }
}
