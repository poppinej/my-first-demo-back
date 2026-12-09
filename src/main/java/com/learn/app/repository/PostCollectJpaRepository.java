package com.learn.app.repository;

import com.learn.app.entity.PostCollectEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 收藏表的 Spring Data 入口，只由 {@link JpaCollectStore} 使用。
 *
 * <p>「我的收藏」用两条原生查询（计数 + 取 id）同时过滤收藏行与帖子可见性，再回表读实体： 帖子撤回草稿或软删除时关系行保留，重新发布后自然回归，不需要补偿逻辑（design D12）。
 */
public interface PostCollectJpaRepository extends JpaRepository<PostCollectEntity, Long> {

    String MINE_FILTER =
            " FROM post_collects c JOIN posts p ON p.id = c.post_id"
                    + " WHERE c.user_id = :userId AND c.deleted_at IS NULL"
                    + " AND p.deleted_at IS NULL AND p.status = 'published'";

    @Query(
            "SELECT c FROM PostCollectEntity c"
                    + " WHERE c.postId = :postId AND c.userId = :userId AND c.deletedAt IS NULL")
    Optional<PostCollectEntity> findActive(
            @Param("postId") long postId, @Param("userId") long userId);

    @Query(
            "SELECT COUNT(c) FROM PostCollectEntity c"
                    + " WHERE c.postId = :postId AND c.deletedAt IS NULL")
    long countActive(@Param("postId") long postId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM PostCollectEntity c WHERE c.postId = :postId AND c.userId = :userId")
    int deleteByOwner(@Param("postId") long postId, @Param("userId") long userId);

    @Query(value = "SELECT COUNT(*)" + MINE_FILTER, nativeQuery = true)
    long countMine(@Param("userId") long userId);

    @Query(
            value =
                    "SELECT c.post_id"
                            + MINE_FILTER
                            + " ORDER BY c.created_at DESC, c.id DESC LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Long> findMineIds(
            @Param("userId") long userId, @Param("size") int size, @Param("offset") long offset);
}
