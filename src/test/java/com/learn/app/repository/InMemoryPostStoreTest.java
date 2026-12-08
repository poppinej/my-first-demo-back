package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收内存实现：标识分配、时间写入、软删除过滤与公开列表口径。 */
class InMemoryPostStoreTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");

    private MutableClock clock;
    private InMemoryPostStore store;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        store = new InMemoryPostStore(clock);
    }

    @Test
    @DisplayName("insert 分配单调递增的标识，并写入来自 Clock 的时间")
    void insertAssignsIdentityAndTimes() {
        PostEntity first = store.insert(draft("first"));
        PostEntity second = store.insert(draft("second"));

        assertThat(second.getId()).isGreaterThan(first.getId());
        assertThat(first.getCreatedAt()).isEqualTo(NOW);
        assertThat(first.getUpdatedAt()).isEqualTo(NOW);
        assertThat(first.getDeletedAt()).isNull();
    }

    @Test
    @DisplayName("findReadable 排除已软删除的帖子，findByIdIncludingDeleted 仍可见")
    void findReadableExcludesDeleted() {
        PostEntity post = store.insert(draft("draft"));

        assertThat(store.markDeleted(post.getId(), clock.instant())).isTrue();

        assertThat(store.findReadable(post.getId())).isEmpty();
        assertThat(store.findByIdIncludingDeleted(post.getId())).isPresent();
    }

    @Test
    @DisplayName("markDeleted 幂等：第二次返回 false")
    void markDeletedIsIdempotent() {
        PostEntity post = store.insert(draft("draft"));

        assertThat(store.markDeleted(post.getId(), clock.instant())).isTrue();
        assertThat(store.markDeleted(post.getId(), clock.instant())).isFalse();
        assertThat(store.markDeleted(9_999L, clock.instant())).isFalse();
    }

    @Test
    @DisplayName("update 推进 updatedAt 并落库")
    void updateAdvancesUpdatedAt() {
        PostEntity inserted = store.insert(draft("before"));
        clock.advance(Duration.ofMinutes(1));

        inserted.setTitle("after");
        PostEntity updated = store.update(inserted);

        assertThat(updated.getUpdatedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
        assertThat(store.findReadable(inserted.getId()).orElseThrow().getTitle())
                .isEqualTo("after");
    }

    @Test
    @DisplayName("findPublished 按 publishedAt 降序、标识升序排列")
    void findPublishedOrdersByPublishedAtThenId() {
        PostEntity older = store.insert(publishedPost("older", NOW));
        PostEntity tieFirst = store.insert(publishedPost("tie-first", NOW));
        clock.advance(Duration.ofMinutes(1));
        PostEntity newer = store.insert(publishedPost("newer", clock.instant()));

        PostPageResult page = store.findPublished(1, 20, null);

        assertThat(page.items())
                .extracting(PostEntity::getId)
                .containsExactly(newer.getId(), older.getId(), tieFirst.getId());
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("findPublished 的 tag 过滤按整项全等匹配")
    void findPublishedFiltersByTagExactly() {
        store.insert(publishedPost("food-one", NOW, List.of("food", "city-walk")));
        store.insert(publishedPost("city-walk", NOW, List.of("city-walk")));
        store.insert(publishedPost("food-two", NOW, List.of("food")));
        store.insert(publishedPost("almost", NOW, List.of("food-tour")));

        PostPageResult page = store.findPublished(1, 20, "food");

        assertThat(page.items())
                .extracting(PostEntity::getTitle)
                .containsExactlyInAnyOrder("food-one", "food-two");
        assertThat(page.total()).isEqualTo(2);
    }

    @Test
    @DisplayName("findPublished 排除草稿与已删除帖子")
    void findPublishedExcludesDraftsAndDeleted() {
        PostEntity kept = store.insert(publishedPost("kept", NOW));
        store.insert(draft("draft"));
        PostEntity removed = store.insert(publishedPost("removed", NOW));
        store.markDeleted(removed.getId(), clock.instant());

        PostPageResult page = store.findPublished(1, 20, null);

        assertThat(page.items()).extracting(PostEntity::getId).containsExactly(kept.getId());
        assertThat(page.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("findPublished 分页切分正确，超出末页返回空 items 与真实 total")
    void findPublishedPaginates() {
        for (int index = 0; index < 3; index++) {
            clock.advance(Duration.ofMinutes(1));
            store.insert(publishedPost("post-" + index, clock.instant()));
        }

        assertThat(store.findPublished(2, 2, null).items()).hasSize(1);

        PostPageResult beyondLast = store.findPublished(3, 2, null);
        assertThat(beyondLast.items()).isEmpty();
        assertThat(beyondLast.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("tags 进出都是不可变拷贝")
    void tagsAreDefensivelyCopied() {
        PostEntity post = draft("copy");
        post.setTags(List.of("food"));

        assertThatThrownBy(() -> post.getTags().add("city-walk"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private PostEntity draft(String title) {
        return draft(title, List.of());
    }

    private PostEntity draft(String title, List<String> tags) {
        PostEntity post = new PostEntity();
        post.setAuthorId(7L);
        post.setTitle(title);
        post.setContent("content of " + title);
        post.setTags(tags);
        post.setStatus(PostStatus.DRAFT);
        return post;
    }

    private PostEntity publishedPost(String title) {
        return publishedPost(title, clock.instant(), List.of());
    }

    private PostEntity publishedPost(String title, Instant publishedAt) {
        return publishedPost(title, publishedAt, List.of());
    }

    private PostEntity publishedPost(String title, Instant publishedAt, List<String> tags) {
        PostEntity post = draft(title, tags);
        post.setStatus(PostStatus.PUBLISHED);
        post.setPublishedAt(publishedAt);
        return post;
    }
}
