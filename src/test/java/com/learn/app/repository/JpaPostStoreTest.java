package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.time.Instant;
import java.util.List;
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

    @Autowired private JpaPostStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void cleanPosts() {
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

        PostPageResult firstPage = store.findPublished(1, 2, null);
        assertThat(firstPage.total()).isEqualTo(3);
        assertThat(firstPage.items())
                .extracting(PostEntity::getId)
                .containsExactly(third.getId(), second.getId());

        PostPageResult secondPage = store.findPublished(2, 2, null);
        assertThat(secondPage.total()).isEqualTo(3);
        assertThat(secondPage.items())
                .extracting(PostEntity::getId)
                .containsExactly(oldest.getId());

        PostPageResult beyondLast = store.findPublished(3, 2, null);
        assertThat(beyondLast.items()).isEmpty();
        assertThat(beyondLast.total()).isEqualTo(3);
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

        PostPageResult matched = store.findPublished(1, 10, "beijing");
        assertThat(matched.total()).isEqualTo(2);
        assertThat(matched.items())
                .extracting(PostEntity::getId)
                .containsExactly(beijingFood.getId(), beijing.getId());

        PostPageResult nothing = store.findPublished(1, 10, "nowhere");
        assertThat(nothing.items()).isEmpty();
        assertThat(nothing.total()).isZero();

        assertThat(store.findPublished(1, 10, null).total()).isEqualTo(3);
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
