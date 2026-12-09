package com.learn.app.repository;

import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 投票表的 Spring Data 入口，只由 {@link JpaPostVoteStore} 使用。
 *
 * <p>统一带 {@code deletedAt IS NULL}：投票取消即删行，这一列本应恒为 {@code null}，但业务读取仍按约定显式过滤， 避免将来引入留痕式删除时悄悄读到废票。
 */
public interface PostVoteJpaRepository extends JpaRepository<PostVoteEntity, Long> {

    @Query(
            "SELECT v FROM PostVoteEntity v"
                    + " WHERE v.postId = :postId AND v.userId = :userId AND v.deletedAt IS NULL")
    Optional<PostVoteEntity> findActive(@Param("postId") long postId, @Param("userId") long userId);

    @Query(
            "SELECT COUNT(v) FROM PostVoteEntity v"
                    + " WHERE v.postId = :postId AND v.voteType = :voteType"
                    + " AND v.deletedAt IS NULL")
    long countActive(@Param("postId") long postId, @Param("voteType") VoteType voteType);

    /** 取消投票：物理删除那一行，返回受影响行数。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM PostVoteEntity v WHERE v.postId = :postId AND v.userId = :userId")
    int deleteByOwner(@Param("postId") long postId, @Param("userId") long userId);

    /** 一页帖子的票数：按票型聚合，本页只关心 up（design D1）。 */
    @Query(
            "SELECT v.postId, COUNT(v) FROM PostVoteEntity v"
                    + " WHERE v.postId IN :postIds AND v.voteType = :voteType"
                    + " AND v.deletedAt IS NULL GROUP BY v.postId")
    List<Object[]> countByPostIds(
            @Param("postIds") Collection<Long> postIds, @Param("voteType") VoteType voteType);
}
