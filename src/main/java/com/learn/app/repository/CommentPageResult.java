package com.learn.app.repository;

import com.learn.app.entity.PostCommentEntity;
import java.util.List;
import java.util.Map;

/**
 * 一页顶层评论、可见顶层评论总数，以及按父评论分组的未删除回复。
 *
 * <p>回复随页一次带回，避免上层再逐条查（design D6）。{@code repliesByRoot} 只含本页顶层评论的键。
 */
public record CommentPageResult(
        List<PostCommentEntity> roots,
        long total,
        Map<Long, List<PostCommentEntity>> repliesByRoot) {}
