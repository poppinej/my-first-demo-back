package com.learn.app.repository;

import com.learn.app.entity.PostCommentEntity;
import java.time.Instant;
import java.util.Optional;

/**
 * 评论的数据访问边界：只做 CRUD 与两层列表查询，不做父评论合法性判断。
 *
 * <p>「能否回复这条父评论」属于业务层（{@code CommentService}）：放进来就没法在不连数据库的单测里验证（与 {@link PostVoteStore} 同一判据）。
 */
public interface PostCommentStore {

    /** 按标识读取，包含已软删除的评论：删除判定需要区分「不存在」与「已删除」。 */
    Optional<PostCommentEntity> find(long commentId);

    /** 插入一条评论；标识与审计时间由实现写入。 */
    void insert(PostCommentEntity comment);

    /** 软删除；已删除或不存在时返回 {@code false}，保证重复删除同形。 */
    boolean markDeleted(long commentId, Instant deletedAt);

    /**
     * 某帖子的顶层评论分页（最新在前），回复内联在结果里。
     *
     * <p>已删除的顶层评论只在仍有未删除回复时保留位置，且计入 {@code total}（design D8）。
     */
    CommentPageResult findThread(long postId, int page, int size);
}
