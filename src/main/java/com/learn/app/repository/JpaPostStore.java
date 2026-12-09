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
    public PostPageResult findPublished(PostQuery query) {
        String tag = query.tag();
        long total = posts.countPublished(tag);
        if (query.cursorMode()) {
            return cursorPage(query, total);
        }

        long offset = query.offset();
        if (total == 0 || offset >= total) {
            return new PostPageResult(List.of(), total, false);
        }

        List<Long> ids =
                switch (query.sort()) {
                    case LATEST -> posts.findPublishedIds(tag, query.size(), offset);
                    case UP_VOTES -> posts.findPublishedIdsByUpVotes(tag, query.size(), offset);
                    case COMMENTS -> posts.findPublishedIdsByComments(tag, query.size(), offset);
                };
        return new PostPageResult(entities(ids), total, offset + ids.size() < total);
    }

    /** 游标模式：多取一条判有无更多，返回前 {@code size} 条；游标由 service 从本页末条编码。 */
    private PostPageResult cursorPage(PostQuery query, long total) {
        PostCursor cursor = query.cursor();
        List<Long> fetched =
                posts.findPublishedIdsAfter(
                        query.tag(), cursor.publishedAt(), cursor.id(), query.size() + 1);
        boolean hasMore = fetched.size() > query.size();
        List<Long> ids = hasMore ? fetched.subList(0, query.size()) : fetched;
        return new PostPageResult(entities(ids), total, hasMore);
    }

    /** 先取 id 再回表：列表顺序由 id 查询决定，回表只负责映射成实体。 */
    private List<PostEntity> entities(List<Long> ids) {
        Map<Long, PostEntity> byId =
                posts.findAllById(ids).stream()
                        .collect(Collectors.toMap(PostEntity::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }
}
