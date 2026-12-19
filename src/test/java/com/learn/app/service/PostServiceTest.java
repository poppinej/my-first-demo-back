package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostDetailResponse;
import com.learn.app.dto.PostListItemResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.dto.PostUpdateRequest;
import com.learn.app.support.FakeKnowledgeIndexer;
import com.learn.app.support.FakePostStatsQuery;
import com.learn.app.support.FakePostStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收帖子服务的行为口径，不经过 HTTP 层。 */
class PostServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final String AUTHOR = "7";
    private static final String OTHER_AUTHOR = "8";

    private MutableClock clock;
    private FakePostStatsQuery stats;
    private FakeKnowledgeIndexer indexer;
    private PostService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        stats = new FakePostStatsQuery();
        indexer = new FakeKnowledgeIndexer();
        service = new PostService(new FakePostStore(clock), stats, clock, indexer);
    }

    @Test
    @DisplayName("创建：省略 status 时为草稿，publishedAt 为空")
    void createsDraftByDefault() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), null), AUTHOR);

        assertThat(created.status()).isEqualTo("draft");
        assertThat(created.publishedAt()).isNull();
        assertThat(created.authorId()).isEqualTo(AUTHOR);
        assertThat(created.createdAt()).isEqualTo("2026-01-01T00:00:00.123Z");
        assertThat(created.updatedAt()).isEqualTo("2026-01-01T00:00:00.123Z");
    }

    @Test
    @DisplayName("创建：status=published 时 publishedAt 非空")
    void createsPublishedPost() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), "published"), AUTHOR);

        assertThat(created.status()).isEqualTo("published");
        assertThat(created.publishedAt()).isEqualTo("2026-01-01T00:00:00.123Z");
    }

    @Test
    @DisplayName("创建：tags 去重保序，content 原样保存")
    void normalizesTagsAndKeepsContentVerbatim() {
        String content = "\n\n  正文 保持原样  \n\n";

        PostDetailResponse created =
                service.create(
                        create("标题", content, null, List.of("food", "food", "city-walk"), null),
                        AUTHOR);

        assertThat(created.tags()).containsExactly("food", "city-walk");
        assertThat(created.content()).isEqualTo(content);
    }

    @Test
    @DisplayName("编辑：部分更新保持其余字段，updatedAt 严格前进")
    void partialUpdateKeepsOtherFields() {
        PostDetailResponse created =
                service.create(
                        create(
                                "标题",
                                "正文",
                                "https://cdn.example.com/a.png",
                                List.of("food"),
                                "published"),
                        AUTHOR);
        clock.advance(Duration.ofMinutes(5));

        PostDetailResponse updated =
                service.update(
                        Long.parseLong(created.id()),
                        patch(request -> request.setTitle("新标题")),
                        AUTHOR);

        assertThat(updated.title()).isEqualTo("新标题");
        assertThat(updated.content()).isEqualTo("正文");
        assertThat(updated.coverImage()).isEqualTo("https://cdn.example.com/a.png");
        assertThat(updated.tags()).containsExactly("food");
        assertThat(updated.status()).isEqualTo("published");
        assertThat(updated.publishedAt()).isEqualTo(created.publishedAt());
        assertThat(updated.updatedAt()).isEqualTo("2026-01-01T00:05:00.123Z");
    }

    @Test
    @DisplayName("编辑：coverImage 与 tags 可被显式清空")
    void clearsCoverAndTags() {
        PostDetailResponse created =
                service.create(
                        create("标题", "正文", "https://cdn.example.com/a.png", List.of("food"), null),
                        AUTHOR);

        PostDetailResponse updated =
                service.update(
                        Long.parseLong(created.id()),
                        patch(
                                request -> {
                                    request.setCoverImage(null);
                                    request.setTags(List.of());
                                }),
                        AUTHOR);

        assertThat(updated.coverImage()).isNull();
        assertThat(updated.tags()).isEmpty();
    }

    @Test
    @DisplayName("编辑：发布后再撤回，publishedAt 回到 null")
    void publishThenWithdrawClearsPublishedAt() {
        PostDetailResponse draft =
                service.create(create("标题", "正文", null, List.of(), null), AUTHOR);
        long id = Long.parseLong(draft.id());

        PostDetailResponse published =
                service.update(id, patch(request -> request.setStatus("published")), AUTHOR);
        clock.advance(Duration.ofMinutes(1));
        PostDetailResponse withdrawn =
                service.update(id, patch(request -> request.setStatus("draft")), AUTHOR);

        assertThat(published.publishedAt()).isNotNull();
        assertThat(withdrawn.publishedAt()).isNull();
        assertThat(withdrawn.status()).isEqualTo("draft");
    }

    @Test
    @DisplayName("编辑：仅改正文不刷新 publishedAt")
    void editingContentKeepsPublishedAt() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), "published"), AUTHOR);
        clock.advance(Duration.ofHours(1));

        PostDetailResponse updated =
                service.update(
                        Long.parseLong(created.id()),
                        patch(request -> request.setContent("新正文")),
                        AUTHOR);

        assertThat(updated.publishedAt()).isEqualTo(created.publishedAt());
        assertThat(updated.content()).isEqualTo("新正文");
    }

    @Test
    @DisplayName("编辑：重复发布不刷新 publishedAt")
    void republishingKeepsPublishedAt() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), "published"), AUTHOR);
        clock.advance(Duration.ofHours(1));

        PostDetailResponse updated =
                service.update(
                        Long.parseLong(created.id()),
                        patch(request -> request.setStatus("published")),
                        AUTHOR);

        assertThat(updated.publishedAt()).isEqualTo(created.publishedAt());
    }

    @Test
    @DisplayName("编辑：空补丁返回 40000")
    void rejectsEmptyPatch() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), null), AUTHOR);

        assertThatThrownBy(
                        () ->
                                service.update(
                                        Long.parseLong(created.id()),
                                        new PostUpdateRequest(),
                                        AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.INVALID_PARAM));
    }

    @Test
    @DisplayName("删除：作者删自己的已发布帖子与草稿都成功")
    void authorDeletesOwnPosts() {
        long publishedId = Long.parseLong(publishedPost("已发布").id());
        long draftId =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        service.delete(publishedId, AUTHOR);
        service.delete(draftId, AUTHOR);

        assertThatThrownBy(() -> service.delete(publishedId, AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.delete(draftId, AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("删除：重复删除与不存在同形，均为 40400")
    void repeatedDeleteReturnsNotFound() {
        long id = Long.parseLong(publishedPost("已发布").id());
        service.delete(id, AUTHOR);

        assertThatThrownBy(() -> service.delete(id, AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.delete(9_999L, AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("删除：非作者删他人草稿返回 40400")
    void otherAuthorCannotDeleteDraft() {
        long draftId =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        assertThatThrownBy(() -> service.delete(draftId, OTHER_AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("删除：非作者删他人已发布帖子返回 40301")
    void otherAuthorCannotDeletePublishedPost() {
        long id = Long.parseLong(publishedPost("已发布").id());

        assertThatThrownBy(() -> service.delete(id, OTHER_AUTHOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.POST_FORBIDDEN));
    }

    @Test
    @DisplayName("详情：匿名可读已发布帖子")
    void anonymousReadsPublishedPost() {
        PostDetailResponse created = publishedPost("已发布");

        PostDetailResponse read = service.read(Long.parseLong(created.id()), Optional.empty());

        assertThat(read.content()).isEqualTo("正文");
        assertThat(read.status()).isEqualTo("published");
    }

    @Test
    @DisplayName("详情：作者可读自己的草稿")
    void authorReadsOwnDraft() {
        long id =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        PostDetailResponse read = service.read(id, Optional.of(AUTHOR));

        assertThat(read.status()).isEqualTo("draft");
    }

    @Test
    @DisplayName("详情：他人读草稿与标识不存在同形，均为 40400")
    void otherReadsDraftAsNotFound() {
        long draftId =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        assertThatThrownBy(() -> service.read(draftId, Optional.of(OTHER_AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.read(9_999L, Optional.empty()))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("互动：作者本人草稿可读但不能互动，返回 40001")
    void authorCannotInteractWithOwnDraft() {
        long draftId =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        assertThat(service.read(draftId, Optional.of(AUTHOR)).status()).isEqualTo("draft");
        assertThatThrownBy(() -> service.requireInteractable(draftId, Long.parseLong(AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.BUSINESS_ERROR));
    }

    @Test
    @DisplayName("互动：他人草稿的互动请求与标识不存在同形，均为 40400")
    void othersCannotInteractWithDraft() {
        long draftId =
                Long.parseLong(
                        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR).id());

        assertThatThrownBy(() -> service.requireInteractable(draftId, Long.parseLong(OTHER_AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.requireInteractable(9_999L, Long.parseLong(OTHER_AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("互动：已发布帖子可互动，已删除帖子不可互动")
    void interactableFollowsPostVisibility() {
        long publishedId = Long.parseLong(publishedPost("已发布").id());

        assertThat(service.requireInteractable(publishedId, Long.parseLong(OTHER_AUTHOR)).getId())
                .isEqualTo(publishedId);

        service.delete(publishedId, AUTHOR);

        assertThatThrownBy(
                        () ->
                                service.requireInteractable(
                                        publishedId, Long.parseLong(OTHER_AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("详情：无效凭证按匿名处理，不阻断公开读")
    void invalidSubjectIsTreatedAsAnonymous() {
        PostDetailResponse created = publishedPost("已发布");

        PostDetailResponse read =
                service.read(Long.parseLong(created.id()), Optional.of("not-a-number"));

        assertThat(read.id()).isEqualTo(created.id());
    }

    @Test
    @DisplayName("详情：删除后不可读")
    void deletedPostIsNotReadable() {
        long id = Long.parseLong(publishedPost("已发布").id());
        service.delete(id, AUTHOR);

        assertThatThrownBy(() -> service.read(id, Optional.of(AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("列表：默认分页参数下只含已发布帖子")
    void listsPublishedPosts() {
        publishedPost("kept");
        service.create(create("草稿", "正文", null, List.of(), null), AUTHOR);

        PostPageResponse page = service.list(1, 20, null, "latest", null);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).extracting(PostListItemResponse::title).containsExactly("kept");
    }

    @Test
    @DisplayName("列表：publishedAt 降序、标识升序，重复请求顺序相同")
    void listsInStableOrder() {
        PostDetailResponse first = publishedPost("first");
        PostDetailResponse second = publishedPost("second");
        clock.advance(Duration.ofMinutes(1));
        PostDetailResponse third = publishedPost("third");

        PostPageResponse page = service.list(1, 20, null, "latest", null);

        assertThat(page.items())
                .extracting(PostListItemResponse::id)
                .containsExactly(third.id(), first.id(), second.id());
        assertThat(service.list(1, 20, null, "latest", null).items()).isEqualTo(page.items());
    }

    @Test
    @DisplayName("列表：最新发布且有更多时给出 nextCursor，末页与计数排序为 null")
    void cursorModeEncodesNextCursor() {
        publishedPost("older");
        clock.advance(Duration.ofMinutes(1));
        publishedPost("newer");

        PostPageResponse firstPage = service.list(1, 1, null, "latest", null);
        assertThat(firstPage.items())
                .extracting(PostListItemResponse::title)
                .containsExactly("newer");
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(firstPage.nextCursor()).isNotBlank();

        PostPageResponse secondPage = service.list(1, 1, null, "latest", firstPage.nextCursor());
        assertThat(secondPage.items())
                .extracting(PostListItemResponse::title)
                .containsExactly("older");
        assertThat(secondPage.page()).isEqualTo(1);
        assertThat(secondPage.hasMore()).isFalse();
        assertThat(secondPage.nextCursor()).isNull();

        PostPageResponse offsetPage = service.list(2, 1, null, "latest", null);
        assertThat(offsetPage.hasMore()).isFalse();
        assertThat(offsetPage.nextCursor()).isNull();

        PostPageResponse counted = service.list(1, 1, null, "upvotes", null);
        assertThat(counted.hasMore()).isTrue();
        assertThat(counted.nextCursor()).isNull();
    }

    @Test
    @DisplayName("列表：游标格式非法按 cursor 字段拒绝")
    void rejectsMalformedCursor() {
        assertThatThrownBy(() -> service.list(1, 20, null, "latest", "not-a-cursor"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> {
                            assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                            assertThat(exception.data())
                                    .isInstanceOfSatisfying(
                                            FieldViolationPayload.class,
                                            payload ->
                                                    assertThat(payload.fields())
                                                            .extracting(FieldViolation::field)
                                                            .containsExactly("cursor"));
                        });
    }

    @Test
    @DisplayName("列表：tag 过滤后 total 同步，未知 tag 返回空集")
    void filtersByTag() {
        service.create(create("food", "正文", null, List.of("food"), "published"), AUTHOR);
        service.create(create("city", "正文", null, List.of("city-walk"), "published"), AUTHOR);

        PostPageResponse food = service.list(1, 20, "food", "latest", null);
        assertThat(food.total()).isEqualTo(1);
        assertThat(food.items()).extracting(PostListItemResponse::title).containsExactly("food");

        PostPageResponse unknown = service.list(1, 20, "nightlife", "latest", null);
        assertThat(unknown.items()).isEmpty();
        assertThat(unknown.total()).isZero();
    }

    @Test
    @DisplayName("列表项：三项互动计数来自统计源，未命中的按 0")
    void listItemsCarryInteractionCounts() {
        PostDetailResponse counted = publishedPost("被统计");
        publishedPost("安静");
        stats.put(Long.parseLong(counted.id()), 3, 5, 2);

        List<PostListItemResponse> items = service.list(1, 20, null, "latest", null).items();

        PostListItemResponse busy =
                items.stream()
                        .filter(item -> item.id().equals(counted.id()))
                        .findFirst()
                        .orElseThrow();
        PostListItemResponse quiet =
                items.stream()
                        .filter(item -> !item.id().equals(counted.id()))
                        .findFirst()
                        .orElseThrow();
        assertThat(busy.commentCount()).isEqualTo(3);
        assertThat(busy.upCount()).isEqualTo(5);
        assertThat(busy.collectCount()).isEqualTo(2);
        assertThat(quiet.commentCount()).isZero();
        assertThat(quiet.upCount()).isZero();
        assertThat(quiet.collectCount()).isZero();
    }

    @Test
    @DisplayName("列表：已删除帖子不出现")
    void excludesDeletedFromList() {
        publishedPost("kept");
        long removed = Long.parseLong(publishedPost("removed").id());
        service.delete(removed, AUTHOR);

        PostPageResponse page = service.list(1, 20, null, "latest", null);

        assertThat(page.items()).extracting(PostListItemResponse::title).containsExactly("kept");
        assertThat(page.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("索引同步：创建、编辑、删除成功后调用 refreshPost(postId)")
    void refreshesKnowledgeIndexAfterMutations() {
        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), "published"), AUTHOR);
        long id = Long.parseLong(created.id());

        service.update(id, patch(request -> request.setTitle("新标题")), AUTHOR);
        service.delete(id, AUTHOR);

        assertThat(indexer.refreshedPostIds()).containsExactly(id, id, id);
    }

    @Test
    @DisplayName("索引同步：refreshPost 抛异常时创建、编辑、删除仍成功")
    void keepsMutationsSucceedingWhenIndexRefreshFails() {
        indexer.failWith(new IllegalStateException("chroma down"));

        PostDetailResponse created =
                service.create(create("标题", "正文", null, List.of(), "published"), AUTHOR);
        long id = Long.parseLong(created.id());
        PostDetailResponse updated =
                service.update(id, patch(request -> request.setTitle("新标题")), AUTHOR);

        assertThat(created.status()).isEqualTo("published");
        assertThat(updated.title()).isEqualTo("新标题");
        assertThatCode(() -> service.delete(id, AUTHOR)).doesNotThrowAnyException();
        assertThat(indexer.refreshedPostIds()).isEmpty();
    }

    private PostDetailResponse publishedPost(String title) {
        return service.create(create(title, "正文", null, List.of(), "published"), AUTHOR);
    }

    private PostUpdateRequest patch(Consumer<PostUpdateRequest> applier) {
        PostUpdateRequest request = new PostUpdateRequest();
        applier.accept(request);
        return request;
    }

    private PostCreateRequest create(
            String title, String content, String coverImage, List<String> tags, String status) {
        return new PostCreateRequest(title, content, coverImage, tags, status);
    }
}
