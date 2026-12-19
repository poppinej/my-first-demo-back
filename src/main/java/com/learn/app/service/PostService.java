package com.learn.app.service;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostDetailResponse;
import com.learn.app.dto.PostListItemResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.dto.PostUpdateRequest;
import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import com.learn.app.repository.PostCursor;
import com.learn.app.repository.PostCursorCodec;
import com.learn.app.repository.PostPageResult;
import com.learn.app.repository.PostQuery;
import com.learn.app.repository.PostSort;
import com.learn.app.repository.PostStats;
import com.learn.app.repository.PostStatsQuery;
import com.learn.app.repository.PostStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 帖子业务层：承担状态迁移、作者与可见性判定、DTO 转换。
 *
 * <p>时间权限（design D10）：{@code createdAt} / {@code updatedAt} 由 store 写，本类只写业务时间 {@code
 * publishedAt}；{@code Instant.now()} 全类 0 处，一律走注入的 {@link Clock}。
 *
 * <p>标识由 store 生成，本类只做字符串化（design D9）。
 */
@Service
public class PostService {

    /** 契约要求时间以 {@code Z} 结尾并保留三位毫秒。 */
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final Logger log = LoggerFactory.getLogger(PostService.class);

    private final PostStore store;
    private final PostStatsQuery stats;
    private final Clock clock;
    private final KnowledgeIndexer indexer;

    public PostService(
            PostStore store, PostStatsQuery stats, Clock clock, KnowledgeIndexer indexer) {
        this.store = store;
        this.stats = stats;
        this.clock = clock;
        this.indexer = indexer;
    }

    public PostDetailResponse create(PostCreateRequest request, String subject) {
        long authorId = authorId(subject);
        PostEntity post = new PostEntity();
        post.setAuthorId(authorId);
        post.setTitle(request.title());
        post.setContent(request.content());
        post.setCoverImage(request.coverImage());
        post.setTags(distinctTags(request.tags()));
        applyStatus(post, request.status() == null ? PostStatus.DRAFT : statusOf(request.status()));
        PostEntity created = store.insert(post);
        refreshIndex(created.getId());
        return toDetail(created);
    }

    /**
     * 部分更新：省略的字段保持原值，显式提交 {@code null} 或空数组清空。
     *
     * <p>先把所有新值算完再一次性写入：任何一个字段非法时抛出异常，实体不会留下半成品修改。
     */
    public PostDetailResponse update(long id, PostUpdateRequest request, String subject) {
        if (request.hasNoRecognizedField()) {
            throw new BusinessException(ErrorCode.INVALID_PARAM, "请求体至少需要一个可修改字段");
        }
        PostEntity post = requireAuthor(id, authorId(subject));

        String title =
                request.isPresent("title")
                        ? requireText(request.getTitle(), "标题不能为空")
                        : post.getTitle();
        String content =
                request.isPresent("content")
                        ? requireText(request.getContent(), "正文不能为空")
                        : post.getContent();
        String coverImage =
                request.isPresent("coverImage") ? request.getCoverImage() : post.getCoverImage();
        List<String> tags =
                request.isPresent("tags") ? distinctTags(request.getTags()) : post.getTags();
        PostStatus status =
                request.isPresent("status")
                        ? statusOf(requireText(request.getStatus(), "状态不能为空"))
                        : post.getStatus();

        post.setTitle(title);
        post.setContent(content);
        post.setCoverImage(coverImage);
        post.setTags(tags);
        applyStatus(post, status);

        PostEntity updated = store.update(post);
        refreshIndex(updated.getId());
        return toDetail(updated);
    }

    /**
     * 软删除：作者立即失去访问权；重复删除与不存在同形（{@code 40400}）。
     *
     * <p>软删除的字段已经存在于 {@code BaseEntity}，MySQL 迁移后换成 {@code deleted_at} 列即可（design D8）。
     */
    public void delete(long id, String subject) {
        requireAuthor(id, authorId(subject));
        store.markDeleted(id, clock.instant());
        refreshIndex(id);
    }

    /** 写路径增量刷新知识索引：尽力而为，失败只记告警（仅异常类名），不影响帖子写入与返回。 */
    private void refreshIndex(long postId) {
        try {
            indexer.refreshPost(postId);
        } catch (RuntimeException ex) {
            log.warn(
                    "assistant-rag 帖子索引同步失败，已跳过: postId={}, error={}",
                    postId,
                    ex.getClass().getSimpleName());
        }
    }

    /**
     * 公开详情：已发布帖子对任何人可读，草稿只对作者可读，其他人得到与「不存在」相同的 404。
     *
     * <p>凭证缺省或不可解析都按匿名处理（值为 {@code 0}，不是合法的雪花标识），读端点不因坏凭证变成 401。
     */
    public PostDetailResponse read(long id, Optional<String> subject) {
        return toDetail(requireReadable(id, subject));
    }

    /**
     * 公开列表：只含已发布帖子，筛选、排序与分页由 store 承担。
     *
     * <p>{@code sort} 的三个取值由 controller 的 {@code @Pattern} 先行拦截，这里只做映射； {@code cursor}
     * 为空时按页码翻页，非空时解码后交给 store（design D4）。
     */
    public PostPageResponse list(int page, int size, String tag, String sort, String cursor) {
        PostSort order = PostSort.fromCode(sort);
        if (order == null) {
            throw new BusinessException(ErrorCode.INVALID_PARAM, "排序只能是 latest、upvotes 或 comments");
        }
        PostQuery query =
                new PostQuery(
                        page,
                        size,
                        tag,
                        order,
                        cursor == null ? null : PostCursorCodec.decode(cursor));
        PostPageResult result = store.findPublished(query);
        return toPage(result, page, size, nextCursor(query, result));
    }

    /**
     * 一页帖子实体转成分页响应：公开列表与「我的收藏」共用同一份列表项口径。
     *
     * <p>两个入口的可见性条件不同（后者还要求本人收藏），但列项形状必须逐字一致；三项计数按页批量取， 未命中的帖子按 0 计（design D3）。
     */
    public PostPageResponse toPage(PostPageResult result, int page, int size) {
        return toPage(result, page, size, null);
    }

    /**
     * 下一页游标：只有最新发布且还有更旧帖子时才有（首页也返回，便于直接转游标）； 计数排序无法用游标继续，收藏列表固定 offset，两者恒为 {@code null}（design D4
     * / D7）。
     */
    private static String nextCursor(PostQuery query, PostPageResult result) {
        if (query.sort() != PostSort.LATEST || !result.hasMore() || result.items().isEmpty()) {
            return null;
        }
        PostEntity last = result.items().get(result.items().size() - 1);
        return PostCursorCodec.encode(new PostCursor(last.getPublishedAt(), last.getId()));
    }

    private PostPageResponse toPage(PostPageResult result, int page, int size, String nextCursor) {
        Map<Long, PostStats> statsByPost = statsByPost(result.items());
        List<PostListItemResponse> items =
                result.items().stream()
                        .map(
                                post ->
                                        toListItem(
                                                post,
                                                statsByPost.getOrDefault(
                                                        post.getId(), PostStats.ZERO)))
                        .toList();
        return new PostPageResponse(
                items, page, size, result.total(), nextCursor, result.hasMore());
    }

    private Map<Long, PostStats> statsByPost(List<PostEntity> items) {
        if (items.isEmpty()) {
            return Map.of();
        }
        return stats.countByPostIds(items.stream().map(PostEntity::getId).toList());
    }

    /**
     * 可见性判定：已删除与不存在同形，草稿只对作者本人可见（design D16）。
     *
     * <p>凭证缺省或不可解析都按匿名处理（值为 {@code 0}，不是合法的雪花标识），读端点不因坏凭证变成 401。
     *
     * <p>公开给投票、收藏、评论三处复用：各写一份就会漏改（design D9）。
     */
    public PostEntity requireReadable(long id, Optional<String> subject) {
        long viewer = viewerIdOf(subject);
        PostEntity post = store.findReadable(id).orElseThrow(PostService::notFound);
        if (post.getStatus() == PostStatus.DRAFT && post.getAuthorId() != viewer) {
            throw notFound();
        }
        return post;
    }

    /**
     * 写端点的可见性判定：不存在与已删除同形（404），他人草稿也是 404；作者对本人草稿返回 {@code 40001}。
     *
     * <p>为什么不复用 {@link #requireAuthor}：互动不要求“是作者”，只要求“帖子可互动”。草稿不能投票、收藏、评论，
     * 但他人看到草稿不能被提示“这是别人的草稿”——所以他人草稿必须回到与不存在同形的 404（design D9）。
     */
    public PostEntity requireInteractable(long id, long viewerId) {
        PostEntity post = store.findReadable(id).orElseThrow(PostService::notFound);
        if (post.getStatus() == PostStatus.PUBLISHED) {
            return post;
        }
        if (post.getAuthorId() != viewerId) {
            throw notFound();
        }
        throw new BusinessException(ErrorCode.BUSINESS_ERROR, "草稿不能互动，请先发布");
    }

    /**
     * 状态迁移：首次发布写入 {@code publishedAt}，重复发布保持原值，撤回草稿清空它。
     *
     * <p>正文编辑不经过这里，因此不会刷新发布时间。
     */
    private void applyStatus(PostEntity post, PostStatus next) {
        if (next == PostStatus.PUBLISHED) {
            if (post.getStatus() != PostStatus.PUBLISHED) {
                post.setPublishedAt(clock.instant());
            }
            post.setStatus(PostStatus.PUBLISHED);
            return;
        }
        post.setStatus(PostStatus.DRAFT);
        post.setPublishedAt(null);
    }

    /** 标签去重并保留首次出现的顺序；省略或空数组都归一为空列表。 */
    private List<String> distinctTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        return List.copyOf(new LinkedHashSet<>(tags));
    }

    /** 显式提交 {@code null} 的文本字段视为非法；清空只留给 {@code coverImage} 与 {@code tags}。 */
    private String requireText(String value, String message) {
        if (value == null) {
            throw new BusinessException(ErrorCode.INVALID_PARAM, message);
        }
        return value;
    }

    /**
     * 作者判定：他人草稿与不存在同形（404），他人已发布帖子返回 40301。
     *
     * <p>写端点共用这一处，避免「漏改一处就是草稿泄露」（design D16）。
     */
    private PostEntity requireAuthor(long id, long authorId) {
        PostEntity post = store.findReadable(id).orElseThrow(PostService::notFound);
        if (post.getAuthorId() == authorId) {
            return post;
        }
        if (post.getStatus() == PostStatus.DRAFT) {
            throw notFound();
        }
        throw new BusinessException(ErrorCode.POST_FORBIDDEN);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }

    /** 凭证 {@code sub} 到作者标识：非十进制时按未认证处理。 */
    private long authorId(String subject) {
        try {
            return Long.parseLong(subject);
        } catch (NumberFormatException exception) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }

    /** 读端点的凭证宽容解析：缺省或非十进制都当匿名（{@code 0} 不是合法雪花标识）。 */
    public long viewerIdOf(Optional<String> subject) {
        if (subject == null || subject.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(subject.get());
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    /** 对外取值到状态枚举：DTO 层已用 {@code @Pattern} 挡住其他取值，这里只做映射。 */
    private PostStatus statusOf(String code) {
        PostStatus status = PostStatus.fromCode(code);
        if (status == null) {
            throw new BusinessException(ErrorCode.INVALID_PARAM, "状态只能是 draft 或 published");
        }
        return status;
    }

    private PostDetailResponse toDetail(PostEntity post) {
        return new PostDetailResponse(
                String.valueOf(post.getId()),
                String.valueOf(post.getAuthorId()),
                post.getTitle(),
                post.getContent(),
                post.getCoverImage(),
                post.getTags(),
                post.getStatus().code(),
                format(post.getPublishedAt()),
                format(post.getCreatedAt()),
                format(post.getUpdatedAt()));
    }

    private PostListItemResponse toListItem(PostEntity post, PostStats stats) {
        return new PostListItemResponse(
                String.valueOf(post.getId()),
                post.getTitle(),
                post.getCoverImage(),
                post.getTags(),
                String.valueOf(post.getAuthorId()),
                format(post.getPublishedAt()),
                stats.commentCount(),
                stats.upCount(),
                stats.collectCount());
    }

    private String format(Instant instant) {
        return instant == null ? null : TIMESTAMP.format(instant);
    }
}
