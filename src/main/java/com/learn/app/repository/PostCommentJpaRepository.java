package com.learn.app.repository;

import com.learn.app.entity.PostCommentEntity;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 评论的 Spring Data 仓库：可见顶层评论与回复批量查询都在这里表达。 */
public interface PostCommentJpaRepository extends JpaRepository<PostCommentEntity, Long> {

    /**
     * 可见顶层评论的条件：未删除，或仍有未删除回复。
     *
     * <p>必须在查询里表达而不是内存过滤：先过滤再算总数会让分页错位（design D8）。
     */
    String VISIBLE_ROOT =
            " FROM post_comments c WHERE c.post_id = :postId AND c.parent_comment_id IS NULL"
                    + " AND (c.deleted_at IS NULL OR EXISTS (SELECT 1 FROM post_comments r"
                    + " WHERE r.parent_comment_id = c.id AND r.deleted_at IS NULL))";

    @Query(value = "SELECT COUNT(*)" + VISIBLE_ROOT, nativeQuery = true)
    long countVisibleRoots(@Param("postId") long postId);

    @Query(
            value =
                    "SELECT c.id"
                            + VISIBLE_ROOT
                            + " ORDER BY c.created_at DESC, c.id DESC LIMIT :size OFFSET :offset",
            nativeQuery = true)
    List<Long> findVisibleRootIds(
            @Param("postId") long postId, @Param("size") int size, @Param("offset") long offset);

    /** 当前页顶层评论的全部未删除回复，按发表时间正序：一次查回，避免逐条查（design D6）。 */
    @Query(
            "SELECT c FROM PostCommentEntity c WHERE c.parentCommentId IN :rootIds"
                    + " AND c.deletedAt IS NULL ORDER BY c.createdAt ASC, c.id ASC")
    List<PostCommentEntity> findReplies(@Param("rootIds") Collection<Long> rootIds);

    /** 一页帖子的评论数：含回复，只数未软删除的行（design D2）。 */
    @Query(
            "SELECT c.postId, COUNT(c) FROM PostCommentEntity c"
                    + " WHERE c.postId IN :postIds AND c.deletedAt IS NULL GROUP BY c.postId")
    List<Object[]> countByPostIds(@Param("postIds") Collection<Long> postIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "UPDATE PostCommentEntity c SET c.deletedAt = :deletedAt"
                    + " WHERE c.id = :id AND c.deletedAt IS NULL")
    int markDeleted(@Param("id") long id, @Param("deletedAt") Instant deletedAt);
}
