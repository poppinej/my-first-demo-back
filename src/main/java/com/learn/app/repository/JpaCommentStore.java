package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.PostCommentEntity;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 评论的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>列表走「先取标识再回表」：分页与计数共用同一份可见条件，回复再按本页标识一次批量取回（design D6 / D8）。
 */
@Repository
public class JpaCommentStore implements PostCommentStore {

    private final PostCommentJpaRepository comments;
    private final SnowflakeIdGenerator idGenerator;

    public JpaCommentStore(PostCommentJpaRepository comments, SnowflakeIdGenerator idGenerator) {
        this.comments = comments;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PostCommentEntity> find(long commentId) {
        return comments.findById(commentId);
    }

    @Override
    @Transactional
    public void insert(PostCommentEntity comment) {
        comment.setId(idGenerator.nextId());
        comment.setDeletedAt(null);
        comment.setVersion(0);
        PostCommentEntity saved = comments.saveAndFlush(comment);
        // 主键已赋值让 Spring Data 走 merge：数据库生成的列只回读到托管副本，必须回填，否则响应里时间为 null。
        comment.setCreatedAt(saved.getCreatedAt());
        comment.setUpdatedAt(saved.getUpdatedAt());
        comment.setVersion(saved.getVersion());
    }

    @Override
    @Transactional
    public boolean markDeleted(long commentId, Instant deletedAt) {
        return comments.markDeleted(commentId, deletedAt) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public CommentPageResult findThread(long postId, int page, int size) {
        long total = comments.countVisibleRoots(postId);
        long offset = Math.max(0L, ((long) page - 1) * size);
        if (total == 0 || offset >= total) {
            return new CommentPageResult(List.of(), total, Map.of());
        }

        List<Long> rootIds = comments.findVisibleRootIds(postId, size, offset);
        Map<Long, PostCommentEntity> byId =
                comments.findAllById(rootIds).stream()
                        .collect(Collectors.toMap(PostCommentEntity::getId, Function.identity()));
        List<PostCommentEntity> roots =
                rootIds.stream().map(byId::get).filter(Objects::nonNull).toList();
        if (roots.isEmpty()) {
            return new CommentPageResult(List.of(), total, Map.of());
        }

        Map<Long, List<PostCommentEntity>> repliesByRoot =
                comments.findReplies(rootIds).stream()
                        .collect(
                                Collectors.groupingBy(
                                        PostCommentEntity::getParentCommentId,
                                        LinkedHashMap::new,
                                        Collectors.toList()));
        return new CommentPageResult(roots, total, repliesByRoot);
    }
}
