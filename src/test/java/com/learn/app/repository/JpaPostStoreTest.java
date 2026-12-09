package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** 验收 data-layer：帖子落库后的标识、审计时间、软删除、列表查询与并发写冲突。 */
@SpringBootTest
class JpaPostStoreTest {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");
    private static final AtomicLong CHILD_IDS = new AtomicLong(8_400_000L);

    @Autowired private JpaPostStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void cleanPosts() {
        jdbc.update("DELETE FROM post_comments");
        jdbc.update("DELETE FROM post_votes");
        jdbc.update("DELETE FROM post_collects");
        jdbc.update("DELETE FROM posts");
    }

    @Test
    @DisplayName("insert 回填雪花 id 与数据库写入的审计时间")
    void insertFillsIdAndAuditTimes() {
        PostEntity saved = store.insert(newPost("第一篇", PostStatus.PUBLISHED, BASE));

        assertThat(saved.getId()).isNotNull().isPositive();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getDeletedAt()).isNull();

        Long rowCount =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM posts WHERE id = ?", Long.class, saved.getId());
        assertThat(rowCount).isEqualTo(1L);
    }

    @Test
    @DisplayName("软删除后业务读取不到，但行仍在且带 deletedAt")
    void markDeletedHidesRowFromReadableQueries() {
        PostEntity saved = store.insert(newPost("待删", PostStatus.PUBLISHED, BASE));
        Instant deletedAt = BASE.plusSeconds(60);

        assertThat(store.markDeleted(saved.getId(), deletedAt)).isTrue();
        assertThat(store.markDeleted(saved.getId(), deletedAt)).isFalse();

        assertThat(store.findReadable(saved.getId())).isEmpty();
        PostEntity deleted = store.findByIdIncludingDeleted(saved.getId()).orElseThrow();
        assertThat(deleted.getDeletedAt()).isEqualTo(deletedAt);
        assertThat(deleted.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("公开列表按发布时间倒序分页，草稿与已删除不出现")
    void findPublishedPaginatesNewestFirst() {
        PostEntity oldest = store.insert(newPost("最早", PostStatus.PUBLISHED, BASE));
        PostEntity second = store.insert(newPost("第二", PostStatus.PUBLISHED, BASE.plusSeconds(10)));
        PostEntity third = store.insert(newPost("第三", PostStatus.PUBLISHED, BASE.plusSeconds(20)));
        store.insert(newPost("草稿", PostStatus.DRAFT, null));
        PostEntity removed =
                store.insert(newPost("已删", PostStatus.PUBLISHED, BASE.plusSeconds(30)));
        store.markDeleted(removed.getId(), BASE.plusSeconds(40));

        PostPageResult firstPage = store.findPublished(latest(1, 2));
        assertThat(firstPage.total()).isEqualTo(3);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(firstPage.items())
                .extracting(PostEntity::getId)
                .containsExactly(third.getId(), second.getId());

        PostPageResult secondPage = store.findPublished(latest(2, 2));
        assertThat(secondPage.total()).isEqualTo(3);
        assertThat(secondPage.hasMore()).isFalse();
        assertThat(secondPage.items())
                .extracting(PostEntity::getId)
                .containsExactly(oldest.getId());

        PostPageResult beyondLast = store.findPublished(latest(3, 2));
        assertThat(beyondLast.items()).isEmpty();
        assertThat(beyondLast.total()).isEqualTo(3);
        assertThat(beyondLast.hasMore()).isFalse();
    }

    @Test
    @DisplayName("游标翻页：多取一条判有无更多，两页不重复，翻过末尾返回空页")
    void cursorPaginatesWithoutOverlap() {
        List<PostEntity> published = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            published.add(
                    store.insert(
                            newPost(
                                    "第" + index + "篇",
                                    PostStatus.PUBLISHED,
                                    BASE.plusSeconds(index * 10L))));
        }

        PostPageResult first = store.findPublished(latest(1, 2));
        assertThat(first.items())
                .extracting(PostEntity::getId)
                .containsExactly(published.get(4).getId(), published.get(3).getId());
        assertThat(first.total()).isEqualTo(5);
        assertThat(first.hasMore()).isTrue();

        PostPageResult second = store.findPublished(after(first, 2));
        assertThat(second.items())
                .extracting(PostEntity::getId)
                .containsExactly(published.get(2).getId(), published.get(1).getId());
        assertThat(second.hasMore()).isTrue();
        assertThat(first.items())
                .extracting(PostEntity::getId)
                .doesNotContainAnyElementsOf(
                        second.items().stream().map(PostEntity::getId).toList());

        PostPageResult third = store.findPublished(after(second, 2));
        assertThat(third.items())
                .extracting(PostEntity::getId)
                .containsExactly(published.get(0).getId());
        assertThat(third.hasMore()).isFalse();

        PostPageResult beyond = store.findPublished(after(third, 2));
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.hasMore()).isFalse();
    }

    @Test
    @DisplayName("按点赞数排序：计数降序，并列时发布时间降序再按标识升序")
    void sortsByUpVotes() {
        PostEntity olderLow = store.insert(newPost("两赞一", PostStatus.PUBLISHED, BASE));
        PostEntity most = store.insert(newPost("五赞", PostStatus.PUBLISHED, BASE.plusSeconds(10)));
        PostEntity newerLow =
                store.insert(newPost("两赞二", PostStatus.PUBLISHED, BASE.plusSeconds(20)));
        PostEntity tieWithOlder = store.insert(newPost("两赞三", PostStatus.PUBLISHED, BASE));
        vote(olderLow.getId(), 2);
        vote(most.getId(), 5);
        vote(newerLow.getId(), 2);
        vote(tieWithOlder.getId(), 2);

        PostPageResult page =
                store.findPublished(new PostQuery(1, 20, null, PostSort.UP_VOTES, null));

        assertThat(page.total()).isEqualTo(4);
        assertThat(page.items())
                .extracting(PostEntity::getId)
                .containsExactly(
                        most.getId(), newerLow.getId(), olderLow.getId(), tieWithOlder.getId());
    }

    @Test
    @DisplayName("按评论数排序：计数降序，计数相同则发布时间降序")
    void sortsByComments() {
        PostEntity quiet = store.insert(newPost("零评论", PostStatus.PUBLISHED, BASE));
        PostEntity busy = store.insert(newPost("三评论", PostStatus.PUBLISHED, BASE.plusSeconds(10)));
        PostEntity middle =
                store.insert(newPost("一评论", PostStatus.PUBLISHED, BASE.plusSeconds(20)));
        comment(quiet.getId(), 0);
        comment(busy.getId(), 3);
        comment(middle.getId(), 1);

        PostPageResult page =
                store.findPublished(new PostQuery(1, 20, null, PostSort.COMMENTS, null));

        assertThat(page.items())
                .extracting(PostEntity::getId)
                .containsExactly(busy.getId(), middle.getId(), quiet.getId());
    }

    @Test
    @DisplayName("标签过滤命中数组元素；空标签与未命中返回空页")
    void findPublishedFiltersByTag() {
        PostEntity beijing =
                store.insert(newPost("北京", PostStatus.PUBLISHED, BASE, List.of("city", "beijing")));
        PostEntity beijingFood =
                store.insert(
                        newPost(
                                "北京美食",
                                PostStatus.PUBLISHED,
                                BASE.plusSeconds(5),
                                List.of("beijing")));
        store.insert(
                newPost("上海", PostStatus.PUBLISHED, BASE.plusSeconds(10), List.of("shanghai")));

        PostPageResult matched =
                store.findPublished(new PostQuery(1, 10, "beijing", PostSort.LATEST, null));
        assertThat(matched.total()).isEqualTo(2);
        assertThat(matched.items())
                .extracting(PostEntity::getId)
                .containsExactly(beijingFood.getId(), beijing.getId());

        PostPageResult nothing =
                store.findPublished(new PostQuery(1, 10, "nowhere", PostSort.LATEST, null));
        assertThat(nothing.items()).isEmpty();
        assertThat(nothing.total()).isZero();

        assertThat(store.findPublished(latest(1, 10)).total()).isEqualTo(3);
    }

    @Test
    @DisplayName("基于旧版本的更新失败，不覆盖他人改动")
    void staleUpdateFailsWithOptimisticLocking() {
        PostEntity saved = store.insert(newPost("原始标题", PostStatus.PUBLISHED, BASE));
        long id = saved.getId();

        PostEntity first = store.findReadable(id).orElseThrow();
        PostEntity stale = store.findReadable(id).orElseThrow();

        first.setTitle("第一个写者");
        store.update(first);

        stale.setTitle("第二个写者");

        assertThatThrownBy(() -> store.update(stale))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(store.findReadable(id).orElseThrow().getTitle()).isEqualTo("第一个写者");
    }

    private static PostEntity newPost(String title, PostStatus status, Instant publishedAt) {
        return newPost(title, status, publishedAt, List.of("city"));
    }

    private static PostQuery latest(int page, int size) {
        return new PostQuery(page, size, null, PostSort.LATEST, null);
    }

    /** 用上一页末条的发布时间与标识构造游标查询；与响应里的 nextCursor 同源。 */
    private static PostQuery after(PostPageResult previous, int size) {
        PostEntity last = previous.items().get(previous.items().size() - 1);
        return new PostQuery(
                1,
                size,
                null,
                PostSort.LATEST,
                new PostCursor(last.getPublishedAt(), last.getId()));
    }

    private void vote(long postId, int count) {
        for (int index = 0; index < count; index++) {
            jdbc.update(
                    "INSERT INTO post_votes (id, post_id, user_id, vote_type) VALUES (?, ?, ?, 'up')",
                    CHILD_IDS.incrementAndGet(),
                    postId,
                    7_000L + index);
        }
    }

    private void comment(long postId, int count) {
        for (int index = 0; index < count; index++) {
            jdbc.update(
                    "INSERT INTO post_comments (id, post_id, author_id, content)"
                            + " VALUES (?, ?, ?, '评论')",
                    CHILD_IDS.incrementAndGet(),
                    postId,
                    6_000L + index);
        }
    }

    private static PostEntity newPost(
            String title, PostStatus status, Instant publishedAt, List<String> tags) {
        PostEntity post = new PostEntity();
        post.setAuthorId(1001L);
        post.setTitle(title);
        post.setContent(title + " 的正文");
        post.setTags(tags);
        post.setStatus(status);
        post.setPublishedAt(publishedAt);
        return post;
    }
}
