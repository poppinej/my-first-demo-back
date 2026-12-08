package com.learn.app.repository;

import com.learn.app.entity.PostEntity;
import java.time.Instant;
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
            @Param("tag") String tag, @Param("size") int size, @Param("offset") int offset);
}
