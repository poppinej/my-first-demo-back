package com.learn.app.service;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.dto.CommentCreateRequest;
import com.learn.app.dto.CommentPageResponse;
import com.learn.app.dto.CommentResponse;
import com.learn.app.entity.NotificationType;
import com.learn.app.entity.PostCommentEntity;
import com.learn.app.entity.PostEntity;
import com.learn.app.repository.CommentPageResult;
import com.learn.app.repository.PostCommentStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 评论业务层：两层结构、删除权限与展示名派生。
 *
 * <p>可见性判定单点复用 {@link PostService}（design D9）：读宽容凭证，写要求帖子已发布。父评论的三种非法形态
 * （指向回复、跨帖子、已删除）统一成字段级错误，避免前端拿到无法定位的通用提示（design D5）。
 *
 * <p>通知：顶层评论通知帖子作者（{@code post_comment}），回复通知被回复顶层评论的作者（{@code comment_reply}，带新回复标识）。
 * 评论删除不撤销通知：规格要求通知保留，点进去呈现既有的「不存在或已删除」。通知失败只记 WARN，不影响评论落库。
 */
@Service
public class CommentService {

    private static final Logger log = LoggerFactory.getLogger(CommentService.class);

    /** 契约要求时间以 {@code Z} 结尾并保留三位毫秒，与帖子响应一致。 */
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final int AUTHOR_NAME_TAIL = 6;

    private final PostCommentStore comments;
    private final PostService posts;
    private final NotificationService notifications;
    private final Clock clock;

    public CommentService(
            PostCommentStore comments,
            PostService posts,
            NotificationService notifications,
            Clock clock) {
        this.comments = comments;
        this.posts = posts;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** 发表评论：父标识为空即顶层评论；正文原样存储，不做去除首尾空白以外的改写。 */
    public CommentResponse create(long postId, CommentCreateRequest request, long authorId) {
        PostEntity post = posts.requireInteractable(postId, authorId);
        Long parentId = parentIdOf(request.parentCommentId());
        PostCommentEntity parent =
                parentId == null ? null : requireTopLevelOfPost(postId, parentId);

        PostCommentEntity comment = new PostCommentEntity();
        comment.setPostId(postId);
        comment.setAuthorId(authorId);
        comment.setParentCommentId(parentId);
        comment.setContent(request.content());
        comments.insert(comment);
        recordNotification(post, parent, comment, authorId);
        return toResponse(comment, List.of());
    }

    /** 评论列表：已发布帖子对任何人可读；匿名也能读（凭证只影响帖子可见性，不影响评论本身）。 */
    public CommentPageResponse list(long postId, int page, int size, Optional<String> subject) {
        posts.requireReadable(postId, subject);
        CommentPageResult result = comments.findThread(postId, page, size);
        List<CommentResponse> items =
                result.roots().stream()
                        .map(
                                root ->
                                        toResponse(
                                                root,
                                                result.repliesByRoot()
                                                        .getOrDefault(root.getId(), List.of())))
                        .toList();
        return new CommentPageResponse(items, page, size, result.total());
    }

    /** 删除自己的评论：帖子不可见（他人草稿/已删除）与不存在同形 404，他人的请求 40302；重复删除也 404（design D8 / D9）。 */
    public void delete(long commentId, long authorId) {
        PostCommentEntity comment =
                comments.find(commentId)
                        .filter(active -> active.getDeletedAt() == null)
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        posts.requireReadable(comment.getPostId(), Optional.of(String.valueOf(authorId)));
        if (comment.getAuthorId() != authorId) {
            throw new BusinessException(ErrorCode.COMMENT_FORBIDDEN);
        }
        comments.markDeleted(commentId, clock.instant());
    }

    /** 展示名由标识派生：取后六位数字，不足六位用全部；昵称能力接入时只改这里（design D10）。 */
    static String authorName(long authorId) {
        String digits = String.valueOf(authorId);
        String tail =
                digits.length() <= AUTHOR_NAME_TAIL
                        ? digits
                        : digits.substring(digits.length() - AUTHOR_NAME_TAIL);
        return "用户" + tail;
    }

    private PostCommentEntity requireTopLevelOfPost(long postId, long parentId) {
        return comments.find(parentId)
                .filter(active -> active.getDeletedAt() == null)
                .filter(top -> top.getParentCommentId() == null)
                .filter(top -> top.getPostId() == postId)
                .orElseThrow(CommentService::parentRejected);
    }

    /**
     * 评论与回复的通知分流：顶层评论通知帖子作者，回复通知父评论作者。
     *
     * <p>标题复用 {@code requireInteractable} 已加载的帖子实体，不额外查询（design 3.3）。
     */
    private void recordNotification(
            PostEntity post, PostCommentEntity parent, PostCommentEntity comment, long authorId) {
        long recipientId = parent == null ? post.getAuthorId() : parent.getAuthorId();
        NotificationType type =
                parent == null ? NotificationType.POST_COMMENT : NotificationType.COMMENT_REPLY;
        Long commentId = parent == null ? null : comment.getId();
        try {
            notifications.record(
                    type, recipientId, authorId, post.getId(), post.getTitle(), commentId);
        } catch (RuntimeException failure) {
            log.warn(
                    "评论通知写入失败，主操作照常返回：postId={}, commentId={}, authorId={}",
                    post.getId(),
                    comment.getId(),
                    authorId,
                    failure);
        }
    }

    private static Long parentIdOf(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException malformed) {
            throw parentRejected();
        }
    }

    private static BusinessException parentRejected() {
        return new BusinessException(
                ErrorCode.INVALID_PARAM,
                "父评论不可回复",
                new FieldViolationPayload(
                        List.of(new FieldViolation("parentCommentId", "只能回复同一篇帖子的未删除顶层评论"))));
    }

    private CommentResponse toResponse(
            PostCommentEntity comment, List<PostCommentEntity> replyEntities) {
        List<CommentResponse> replies =
                replyEntities.stream().map(reply -> toResponse(reply, List.of())).toList();
        boolean deleted = comment.getDeletedAt() != null;
        return new CommentResponse(
                String.valueOf(comment.getId()),
                comment.getParentCommentId() == null
                        ? null
                        : String.valueOf(comment.getParentCommentId()),
                deleted ? null : String.valueOf(comment.getAuthorId()),
                deleted ? null : authorName(comment.getAuthorId()),
                deleted ? null : comment.getContent(),
                format(comment.getCreatedAt()),
                deleted,
                replies.size(),
                replies);
    }

    private String format(Instant instant) {
        return instant == null ? null : TIMESTAMP.format(instant);
    }
}
