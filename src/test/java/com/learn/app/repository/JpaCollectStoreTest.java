package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.dto.PostCreateRequest;
import com.learn.app.entity.PostCollectEntity;
import com.learn.app.entity.PostEntity;
import com.learn.app.service.PostService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收「我的收藏」的 SQL 口径：真库 join 过滤、排序与分页。
 *
 * <p>{@code CollectServiceTest} 用 fake store 验证业务口径，覆盖不到原生查询；这里的断言与 spec 场景一一对应。
 */
@SpringBootTest
class JpaCollectStoreTest {

    private static final String AUTHOR = "9501";

    @Autowired private PostCollectStore collects;
    @Autowired private PostService posts;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("按收藏时间倒序：同一毫秒内由收藏行标识兜底")
    void ordersByCollectTimeDescending() {
        long earlier = publishedPost("先收藏");
        collect(9101L, earlier);
        long later = publishedPost("后收藏");
        collect(9101L, later);

        PostPageResult page = collects.findMine(9101L, 1, 20);

        assertThat(page.items()).extracting(PostEntity::getId).containsExactly(later, earlier);
    }

    @Test
    @DisplayName("只含已发布未删除帖子：撤回草稿不出现，重新发布后回归")
    void keepsOnlyVisiblePublishedPosts() {
        long kept = publishedPost("保留");
        long drafted = publishedPost("会撤回");
        long removed = publishedPost("会删除");
        collect(9102L, kept);
        collect(9102L, drafted);
        collect(9102L, removed);

        jdbc.update("UPDATE posts SET status = 'draft', published_at = NULL WHERE id = ?", drafted);
        jdbc.update("UPDATE posts SET deleted_at = NOW(3) WHERE id = ?", removed);

        PostPageResult hidden = collects.findMine(9102L, 1, 20);
        assertThat(hidden.total()).isEqualTo(1);
        assertThat(hidden.items()).extracting(PostEntity::getId).containsExactly(kept);

        jdbc.update(
                "UPDATE posts SET status = 'published', published_at = NOW(3) WHERE id = ?",
                drafted);

        PostPageResult restored = collects.findMine(9102L, 1, 20);
        assertThat(restored.total()).isEqualTo(2);
        assertThat(restored.items()).extracting(PostEntity::getId).containsOnly(kept, drafted);
    }

    @Test
    @DisplayName("分页：总数是可见收藏数，越界页为空")
    void paginatesVisibleCollections() {
        for (int index = 0; index < 25; index++) {
            collect(9103L, publishedPost("帖子" + index));
        }

        PostPageResult first = collects.findMine(9103L, 1, 20);
        PostPageResult second = collects.findMine(9103L, 2, 20);
        PostPageResult beyond = collects.findMine(9103L, 3, 20);

        assertThat(first.total()).isEqualTo(25);
        assertThat(first.items()).hasSize(20);
        assertThat(second.items()).hasSize(5);
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(25);
    }

    private long publishedPost(String title) {
        return Long.parseLong(
                posts.create(
                                new PostCreateRequest(title, "正文", null, List.of(), "published"),
                                AUTHOR)
                        .id());
    }

    private void collect(long userId, long postId) {
        PostCollectEntity entity = new PostCollectEntity();
        entity.setPostId(postId);
        entity.setUserId(userId);
        collects.insert(entity);
    }
}
