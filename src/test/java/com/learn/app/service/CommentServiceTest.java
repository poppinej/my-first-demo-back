package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.dto.CommentCreateRequest;
import com.learn.app.dto.CommentPageResponse;
import com.learn.app.dto.CommentResponse;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import com.learn.app.support.FakeActorProfileStore;
import com.learn.app.support.FakeCommentStore;
import com.learn.app.support.FakeKnowledgeIndexer;
import com.learn.app.support.FakeNotificationStore;
import com.learn.app.support.FakePostStatsQuery;
import com.learn.app.support.FakePostStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收评论的两层结构、删除权限与评论通知，不经过 HTTP 层。 */
class CommentServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final String AUTHOR = "9";
    private static final long READER = 7L;
    private static final long OTHER = 8L;

    private MutableClock clock;
    private FakePostStore postStore;
    private FakeCommentStore comments;
    private FakeNotificationStore notifications;
    private PostService posts;
    private CommentService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        postStore = new FakePostStore(clock);
        comments = new FakeCommentStore(clock);
        posts =
                new PostService(
                        postStore, new FakePostStatsQuery(), clock, new FakeKnowledgeIndexer());
        notifications = new FakeNotificationStore(clock);
        service =
                new CommentService(
                        comments,
                        posts,
                        new NotificationService(notifications, new FakeActorProfileStore(), clock),
                        clock);
    }

    @Test
    @DisplayName("顶层评论通知帖子作者：类型 post_comment，不带评论标识")
    void topLevelCommentNotifiesPostAuthor() {
        long postId = publishedPost("标题");

        service.create(postId, request("写得很清楚", null), READER);

        assertThat(notifications.all()).hasSize(1);
        NotificationEntity saved = notifications.all().get(0);
        assertThat(saved.getType()).isEqualTo(NotificationType.POST_COMMENT);
        assertThat(saved.getRecipientId()).isEqualTo(Long.parseLong(AUTHOR));
        assertThat(saved.getActorId()).isEqualTo(READER);
        assertThat(saved.getPostId()).isEqualTo(postId);
        assertThat(saved.getPostTitle()).isEqualTo("标题");
        assertThat(saved.getCommentId()).isNull();
    }

    @Test
    @DisplayName("回复通知父评论作者：类型 comment_reply，带出新回复标识")
    void replyNotifiesParentAuthor() {
        long postId = publishedPost("标题");
        long rootId = idOf(service.create(postId, request("顶层", null), READER));
        notifications.clear();

        long replyId = idOf(service.create(postId, request("我也这么想", rootId), OTHER));

        assertThat(notifications.all()).hasSize(1);
        NotificationEntity saved = notifications.all().get(0);
        assertThat(saved.getType()).isEqualTo(NotificationType.COMMENT_REPLY);
        assertThat(saved.getRecipientId()).isEqualTo(READER);
        assertThat(saved.getActorId()).isEqualTo(OTHER);
        assertThat(saved.getPostId()).isEqualTo(postId);
        assertThat(saved.getCommentId()).isEqualTo(replyId);
    }

    @Test
    @DisplayName("在自己帖子上评论与自回复都不产生通知")
    void selfCommentIsNotNotified() {
        long postId = publishedPost("标题");
        long authorId = Long.parseLong(AUTHOR);

        long rootId = idOf(service.create(postId, request("自评", null), authorId));
        service.create(postId, request("自回复", rootId), authorId);

        assertThat(notifications.size()).isZero();
    }

    @Test
    @DisplayName("删除评论不撤销通知：规格要求通知保留，点进去看到已删除")
    void deletingCommentKeepsNotification() {
        long postId = publishedPost("标题");
        long commentId = idOf(service.create(postId, request("会被删除", null), READER));

        service.delete(commentId, READER);

        assertThat(notifications.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("发表顶层评论：父为空、未删除、作者取自凭证")
    void createsTopLevelComment() {
        long postId = publishedPost("标题");

        CommentResponse created = service.create(postId, request("写得很清楚", null), READER);

        assertThat(created.parentCommentId()).isNull();
        assertThat(created.deleted()).isFalse();
        assertThat(created.authorId()).isEqualTo(String.valueOf(READER));
        assertThat(created.authorName()).isEqualTo("用户7");
        assertThat(created.content()).isEqualTo("写得很清楚");
        assertThat(created.createdAt()).isEqualTo("2026-01-01T00:00:00.123Z");
        assertThat(created.replyCount()).isZero();
        assertThat(created.replies()).isEmpty();
    }

    @Test
    @DisplayName("正文原样存储：首尾空格与换行都不被改写")
    void keepsContentVerbatim() {
        long postId = publishedPost("标题");
        String verbatim = "  第一行\n第二行  ";

        CommentResponse created = service.create(postId, request(verbatim, null), READER);

        assertThat(created.content()).isEqualTo(verbatim);
        assertThat(service.list(postId, 1, 20, Optional.empty()).items())
                .extracting(CommentResponse::content)
                .containsExactly(verbatim);
    }

    @Test
    @DisplayName("回复顶层评论：父标识回传，父评论的回复数增加")
    void repliesToTopLevelComment() {
        long postId = publishedPost("标题");
        long rootId = idOf(service.create(postId, request("顶层", null), READER));

        CommentResponse reply = service.create(postId, request("我也这么想", rootId), OTHER);

        assertThat(reply.parentCommentId()).isEqualTo(String.valueOf(rootId));
        CommentResponse root = service.list(postId, 1, 20, Optional.empty()).items().get(0);
        assertThat(root.replyCount()).isEqualTo(1);
        assertThat(root.replies()).extracting(CommentResponse::content).containsExactly("我也这么想");
    }

    @Test
    @DisplayName("对回复再回复被拒：字段级错误指向 parentCommentId")
    void rejectsReplyToReply() {
        long postId = publishedPost("标题");
        long rootId = idOf(service.create(postId, request("顶层", null), READER));
        long replyId = idOf(service.create(postId, request("回复", rootId), OTHER));

        assertParentRejected(postId, replyId);
    }

    @Test
    @DisplayName("父评论属于另一篇帖子时被拒")
    void rejectsParentFromAnotherPost() {
        long postId = publishedPost("标题");
        long otherPostId = publishedPost("另一篇");
        long foreignRoot = idOf(service.create(otherPostId, request("别处的顶层", null), READER));

        assertParentRejected(postId, foreignRoot);
    }

    @Test
    @DisplayName("父评论已被删除时被拒")
    void rejectsDeletedParent() {
        long postId = publishedPost("标题");
        long rootId = idOf(service.create(postId, request("将被删除", null), READER));
        service.delete(rootId, READER);

        assertParentRejected(postId, rootId);
    }

    @Test
    @DisplayName("父评论不存在时被拒")
    void rejectsUnknownParent() {
        long postId = publishedPost("标题");

        assertParentRejected(postId, 987654321L);
    }

    @Test
    @DisplayName("删除权限：只有作者能删自己的评论")
    void onlyAuthorCanDelete() {
        long postId = publishedPost("标题");
        long commentId = idOf(service.create(postId, request("我的评论", null), READER));

        assertThatThrownBy(() -> service.delete(commentId, OTHER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.COMMENT_FORBIDDEN));

        service.delete(commentId, READER);

        assertThat(comments.find(commentId).orElseThrow().getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("重复删除与不存在同形：都是 404")
    void repeatDeleteAndUnknownAreNotFound() {
        long postId = publishedPost("标题");
        long commentId = idOf(service.create(postId, request("会删两次", null), READER));
        service.delete(commentId, READER);

        assertThatThrownBy(() -> service.delete(commentId, READER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.delete(987654321L, READER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("展示名由标识派生：取后六位，不足六位用全部")
    void derivesAuthorNameFromIdentifier() {
        long postId = publishedPost("标题");

        CommentResponse longId = service.create(postId, request("长标识", null), 89012345L);
        CommentResponse shortId = service.create(postId, request("短标识", null), 12345L);

        assertThat(longId.authorName()).isEqualTo("用户012345");
        assertThat(shortId.authorName()).isEqualTo("用户12345");
    }

    @Test
    @DisplayName("顶层评论默认每页 20 条，最新在前")
    void listsNewestFirstWithDefaultPageSize() {
        long postId = publishedPost("标题");
        long last = 0;
        for (int index = 0; index < 25; index++) {
            clock.advance(Duration.ofSeconds(1));
            last = idOf(service.create(postId, request("评论" + index, null), READER));
        }

        CommentPageResponse page = service.list(postId, 1, 20, Optional.empty());

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(25);
        assertThat(page.items()).hasSize(20);
        assertThat(page.items().get(0).id()).isEqualTo(String.valueOf(last));
    }

    @Test
    @DisplayName("有回复的已删除评论：保留占位，正文与作者全为 null")
    void deletedRootWithRepliesKeepsPlaceholder() {
        long postId = publishedPost("标题");
        long rootId = idOf(service.create(postId, request("会被删除", null), READER));
        service.create(postId, request("回复一", rootId), OTHER);
        service.create(postId, request("回复二", rootId), OTHER);
        service.delete(rootId, READER);

        CommentPageResponse page = service.list(postId, 1, 20, Optional.empty());

        assertThat(page.total()).isEqualTo(1);
        CommentResponse placeholder = page.items().get(0);
        assertThat(placeholder.deleted()).isTrue();
        assertThat(placeholder.content()).isNull();
        assertThat(placeholder.authorId()).isNull();
        assertThat(placeholder.authorName()).isNull();
        assertThat(placeholder.replies())
                .extracting(CommentResponse::content)
                .containsExactly("回复一", "回复二");
    }

    @Test
    @DisplayName("无回复的已删除评论：不出现，也不计入总数")
    void deletedRootWithoutRepliesDisappears() {
        long postId = publishedPost("标题");
        service.create(postId, request("留下的", null), READER);
        long removed = idOf(service.create(postId, request("会被删除", null), READER));
        service.delete(removed, READER);

        CommentPageResponse page = service.list(postId, 1, 20, Optional.empty());

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).extracting(CommentResponse::content).containsExactly("留下的");
    }

    @Test
    @DisplayName("可见性委托：本人草稿 40001，他人草稿与已删除帖子 404")
    void visibilityIsDelegated() {
        long draft = draftPost();
        assertThatThrownBy(
                        () -> service.create(draft, request("草稿评论", null), Long.parseLong(AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.BUSINESS_ERROR));

        assertThatThrownBy(() -> service.list(draft, 1, 20, Optional.of(String.valueOf(READER))))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        long deleted = publishedPost("将被删除");
        posts.delete(deleted, AUTHOR);
        assertThatThrownBy(() -> service.list(deleted, 1, 20, Optional.empty()))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("帖子已删除：作者与非作者删除评论都按不存在处理")
    void deletingOnHiddenPostIsNotFound() {
        long postId = publishedPost("将被删除的帖子");
        long commentId = Long.parseLong(service.create(postId, request("留着", null), READER).id());
        posts.delete(postId, AUTHOR);

        assertThatThrownBy(() -> service.delete(commentId, OTHER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.delete(commentId, READER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThat(comments.find(commentId).orElseThrow().getDeletedAt()).isNull();
    }

    private void assertParentRejected(long postId, long parentCommentId) {
        assertThatThrownBy(() -> service.create(postId, request("回复", parentCommentId), READER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> {
                            assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                            assertThat(((FieldViolationPayload) exception.data()).fields())
                                    .extracting(violation -> violation.field())
                                    .containsExactly("parentCommentId");
                        });
    }

    private static CommentCreateRequest request(String content, Long parentCommentId) {
        return new CommentCreateRequest(
                content, parentCommentId == null ? null : String.valueOf(parentCommentId));
    }

    private static long idOf(CommentResponse response) {
        return Long.parseLong(response.id());
    }

    private long publishedPost(String title) {
        return Long.parseLong(
                posts.create(
                                new PostCreateRequest(title, "正文", null, List.of(), "published"),
                                AUTHOR)
                        .id());
    }

    private long draftPost() {
        return Long.parseLong(
                posts.create(new PostCreateRequest("草稿", "正文", null, List.of(), null), AUTHOR)
                        .id());
    }
}
