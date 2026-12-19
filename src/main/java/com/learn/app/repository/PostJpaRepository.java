package com.learn.app.repository;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 帖子表的 Spring Data 入口，只由 {@link JpaPostStore} 使用。
 *
 * <p>公开列表用两条原生查询（计数 + 取 id）再回表读实体：{@code tags} 是 MySQL 的 {@code JSON} 列，命中判断要靠 {@code
 * JSON_CONTAINS}，而原生查询直接映射实体容易踩 JSON 与列别名的坑，取 id 再走 JPQL 更稳。
 */
public interface PostJpaRepository extends JpaRepository<PostEntity, Long> {

    String PUBLISHED_FILTER =
            " FROM posts WHERE status = 'published' AND deleted_at IS NULL"
                    + " AND (:tag IS NULL OR JSON_CONTAINS(tags, JSON_QUOTE(:tag)))";

    /** 幂等软删除：只对未删除的行生效，返回受影响行数。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "UPDATE PostEntity p SET p.deletedAt = :deletedAt, p.version = p.version + 1"
                    + " WHERE p.id = :id AND p.deletedAt IS NULL")
    int markDeleted(@Param("id") long id, @Param("deletedAt") Instant deletedAt);

    @Query(value = "SELECT COUNT(*)" + PUBLISHED_FILTER, nativeQuery = true)
    long countPublished(@Param("tag") String tag);

    @Query(
            value =
                    "SELECT id"
                            + PUBLISHED_FILTER
                            + " ORDER BY published_at DESC, id ASC LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Long> findPublishedIds(
            @Param("tag") String tag, @Param("size") int size, @Param("offset") long offset);

    /**
     * 游标翻页的取 id 语句：只取最新发布序列里排在 {@code (publishedAt, id)} 之后的帖子。
     *
     * <p>排序键与 {@link #findPublishedIds} 一致，所以游标位置不会与 offset 分页错开；多取一条由调用方判定 {@code hasMore}（design
     * D4）。
     */
    @Query(
            value =
                    "SELECT id FROM posts WHERE status = 'published' AND deleted_at IS NULL"
                            + " AND (:tag IS NULL OR JSON_CONTAINS(tags, JSON_QUOTE(:tag)))"
                            + " AND (published_at < :publishedAt"
                            + " OR (published_at = :publishedAt AND id > :id))"
                            + " ORDER BY published_at DESC, id ASC LIMIT :size",
            nativeQuery = true)
    List<Long> findPublishedIdsAfter(
            @Param("tag") String tag,
            @Param("publishedAt") Instant publishedAt,
            @Param("id") long id,
            @Param("size") int size);

    /**
     * 按点赞数排序的取 id 语句。
     *
     * <p>子查询按帖聚合 up 票，排序键为「计数 DESC, published_at DESC, id ASC」，让并列时次序确定（design D5）。
     */
    @Query(
            value =
                    "SELECT p.id FROM posts p"
                            + " WHERE p.status = 'published' AND p.deleted_at IS NULL"
                            + " AND (:tag IS NULL OR JSON_CONTAINS(p.tags, JSON_QUOTE(:tag)))"
                            + " ORDER BY (SELECT COUNT(*) FROM post_votes v"
                            + " WHERE v.post_id = p.id AND v.vote_type = 'up' AND v.deleted_at IS NULL)"
                            + " DESC, p.published_at DESC, p.id ASC LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Long> findPublishedIdsByUpVotes(
            @Param("tag") String tag, @Param("size") int size, @Param("offset") long offset);

    /** 按评论数排序的取 id 语句；口径与列表计数一致：含回复、只数未软删除的行。 */
    @Query(
            value =
                    "SELECT p.id FROM posts p"
                            + " WHERE p.status = 'published' AND p.deleted_at IS NULL"
                            + " AND (:tag IS NULL OR JSON_CONTAINS(p.tags, JSON_QUOTE(:tag)))"
                            + " ORDER BY (SELECT COUNT(*) FROM post_comments c"
                            + " WHERE c.post_id = p.id AND c.deleted_at IS NULL)"
                            + " DESC, p.published_at DESC, p.id ASC LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Long> findPublishedIdsByComments(
            @Param("tag") String tag, @Param("size") int size, @Param("offset") long offset);

    /** 知识索引/检索回表：按 id 批量取已发布且未软删除的帖子，发布时间降序 + id 升序。 */
    @Query(
            """
            SELECT p FROM PostEntity p
            WHERE p.id IN :ids
              AND p.status = :status
              AND p.deletedAt IS NULL
            ORDER BY p.publishedAt DESC, p.id ASC
            """)
    List<PostEntity> findPublishedByIds(
            @Param("ids") Collection<Long> ids, @Param("status") PostStatus status);
}
