package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.PostEntity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 帖子的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>{@code id} 由 {@link SnowflakeIdGenerator} 生成（不用 {@code AUTO_INCREMENT}），{@code createdAt} /
 * {@code updatedAt} 由数据库默认值与 {@code ON UPDATE} 写入，实体侧只回读。
 *
 * <p>软删除的过滤写在查询里而不是基类的全局过滤：归档、审计与恢复查询仍需看到已删除行。
 */
@Repository
public class JpaPostStore implements PostStore {

    private final PostJpaRepository posts;
    private final SnowflakeIdGenerator idGenerator;

    public JpaPostStore(PostJpaRepository posts, SnowflakeIdGenerator idGenerator) {
        this.posts = posts;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional
    public PostEntity insert(PostEntity post) {
        post.setId(idGenerator.nextId());
        post.setDeletedAt(null);
        post.setVersion(0);
        return posts.saveAndFlush(post);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PostEntity> findReadable(long id) {
        return posts.findById(id).filter(post -> post.getDeletedAt() == null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PostEntity> findByIdIncludingDeleted(long id) {
        return posts.findById(id);
    }

    @Override
    @Transactional
    public PostEntity update(PostEntity post) {
        return posts.saveAndFlush(post);
    }

    @Override
    @Transactional
    public boolean markDeleted(long id, Instant deletedAt) {
        return posts.markDeleted(id, deletedAt) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public PostPageResult findPublished(int page, int size, @Nullable String tag) {
        long total = posts.countPublished(tag);
        int offset = Math.max(0, (page - 1) * size);
        if (total == 0 || offset >= total) {
            return new PostPageResult(List.of(), total);
        }

        List<Long> ids = posts.findPublishedIds(tag, size, offset);
        Map<Long, PostEntity> byId =
                posts.findAllById(ids).stream()
                        .collect(Collectors.toMap(PostEntity::getId, Function.identity()));
        List<PostEntity> items = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        return new PostPageResult(items, total);
    }
}
