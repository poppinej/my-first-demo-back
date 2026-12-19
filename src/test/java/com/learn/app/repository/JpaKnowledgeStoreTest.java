package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收知识读取端口（{@link KnowledgeStore}）的公开可见性口径、排序、分页与按 id 回表。
 *
 * <p>种子基线：5 城市 + 10 个已发布景点（ID 段 1–9 / 101–110）；测试专用行使用 ID 段 900–999，每个用例前后清理，不触碰种子。
 */
@SpringBootTest
class JpaKnowledgeStoreTest {

    @Autowired private KnowledgeStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void removeTestRows() {
        jdbc.update("DELETE FROM attractions WHERE id BETWEEN 90 AND 99 OR id BETWEEN 900 AND 999");
        jdbc.update("DELETE FROM cities WHERE id BETWEEN 900 AND 999");
        jdbc.update("DELETE FROM posts WHERE id BETWEEN 900 AND 999");
    }

    @Test
    @DisplayName("景点：只读已发布且未软删、所属城市未软删的行，草稿/归档/软删不占分页名额")
    void loadsOnlyVisibleAttractions() {
        insertAttraction(900, "draft-top", "草稿满分", 5.0, 1, "draft", null);
        insertAttraction(901, "archived-top", "归档满分", 5.0, 1, "archived", null);
        insertAttraction(902, "deleted-top", "已删满分", 5.0, 1, "published", Instant.now());
        insertCity(903, "sunken-city", "沉没城市", Instant.now());
        insertAttraction(904, "city-hidden", "城市已删", 5.0, 903, "published", null);

        List<KnowledgeAttraction> all = store.loadVisibleAttractions(0, 50);

        assertThat(all).hasSize(10);
        assertThat(all)
                .extracting(KnowledgeAttraction::name)
                .doesNotContain("草稿满分", "归档满分", "已删满分", "城市已删");
    }

    @Test
    @DisplayName("景点：评分降序、同分按 id 升序，分页偏移生效，越界返回空")
    void attractionsSortByRatingThenIdAndPaginate() {
        List<KnowledgeAttraction> firstPage = store.loadVisibleAttractions(0, 2);
        assertThat(firstPage).extracting(KnowledgeAttraction::id).containsExactly(101L, 102L);
        assertThat(firstPage.get(0).name()).isEqualTo("故宫博物院");
        assertThat(firstPage.get(0).cityName()).isEqualTo("北京");
        assertThat(firstPage.get(0).topic()).isEqualTo("history");
        assertThat(firstPage.get(0).summary()).isNotBlank();
        assertThat(firstPage.get(0).address()).isEqualTo("北京市东城区景山前街4号");
        assertThat(firstPage.get(0).openingHours()).isEqualTo("08:30-17:00（周一闭馆）");
        assertThat(firstPage.get(0).ticketPrice()).isEqualTo("60 元（旺季）");
        assertThat(firstPage.get(0).description()).contains("## 亮点");

        assertThat(store.loadVisibleAttractions(1, 2))
                .extracting(KnowledgeAttraction::id)
                .containsExactly(102L, 103L);
        assertThat(store.loadVisibleAttractions(2, 2))
                .extracting(KnowledgeAttraction::id)
                .containsExactly(103L, 104L);
        assertThat(store.loadVisibleAttractions(10, 2)).isEmpty();
    }

    @Test
    @DisplayName("景点：按 id 回表只返回当前可见行，空集合返回空")
    void loadsVisibleAttractionsByIds() {
        insertAttraction(920, "visible-extra", "可见补充", 4.2, 2, "published", null);
        insertAttraction(921, "draft-by-id", "草稿行", 4.2, 1, "draft", null);
        insertAttraction(922, "deleted-by-id", "已删行", 4.2, 1, "published", Instant.now());
        insertCity(923, "sunken-by-id", "沉没城市", Instant.now());
        insertAttraction(924, "city-hidden-by-id", "城市已删行", 4.2, 923, "published", null);

        List<KnowledgeAttraction> found =
                store.loadVisibleAttractionsByIds(List.of(101L, 920L, 921L, 922L, 924L, 9_999L));

        assertThat(found).extracting(KnowledgeAttraction::id).containsExactlyInAnyOrder(101L, 920L);
        assertThat(found)
                .filteredOn(attraction -> attraction.id() == 920L)
                .singleElement()
                .satisfies(
                        attraction -> {
                            assertThat(attraction.name()).isEqualTo("可见补充");
                            assertThat(attraction.cityName()).isEqualTo("上海");
                        });

        assertThat(store.loadVisibleAttractionsByIds(List.of())).isEmpty();
    }

    @Test
    @DisplayName("帖子：只读已发布且未软删的行，发布时间降序、同刻按 id 升序，分页生效")
    void loadsPublishedPostsInPublishedOrderAndPaginates() {
        insertPost(
                900,
                "最早发布",
                "正文A",
                "[\"food\"]",
                "published",
                Instant.parse("2026-01-01T00:00:00Z"),
                null);
        insertPost(
                901,
                "最新发布",
                "正文B",
                "[\"city-walk\",\"food\"]",
                "published",
                Instant.parse("2026-01-03T00:00:00Z"),
                null);
        insertPost(
                902, "次新发布", "正文C", "[]", "published", Instant.parse("2026-01-02T00:00:00Z"), null);
        insertPost(903, "草稿", "正文D", "[]", "draft", null, null);
        insertPost(
                904,
                "已删",
                "正文E",
                "[]",
                "published",
                Instant.parse("2026-01-04T00:00:00Z"),
                Instant.now());

        List<KnowledgePost> firstPage = store.loadPublishedPosts(0, 2);

        assertThat(firstPage).extracting(KnowledgePost::id).containsExactly(901L, 902L);
        KnowledgePost newest = firstPage.get(0);
        assertThat(newest.title()).isEqualTo("最新发布");
        assertThat(newest.content()).isEqualTo("正文B");
        assertThat(newest.tags()).containsExactly("city-walk", "food");

        assertThat(store.loadPublishedPosts(2, 2))
                .extracting(KnowledgePost::id)
                .containsExactly(900L);
        assertThat(store.loadPublishedPosts(3, 2)).isEmpty();
        assertThat(store.loadPublishedPosts(0, 50))
                .extracting(KnowledgePost::title)
                .doesNotContain("草稿", "已删");
    }

    @Test
    @DisplayName("帖子：按 id 回表只返回可见行，空集合返回空")
    void loadsPublishedPostsByIds() {
        insertPost(
                901,
                "可见帖子",
                "正文B",
                "[\"food\"]",
                "published",
                Instant.parse("2026-01-03T00:00:00Z"),
                null);
        insertPost(903, "草稿", "正文D", "[]", "draft", null, null);
        insertPost(
                904,
                "已删",
                "正文E",
                "[]",
                "published",
                Instant.parse("2026-01-04T00:00:00Z"),
                Instant.now());

        List<KnowledgePost> found =
                store.loadPublishedPostsByIds(List.of(901L, 903L, 904L, 9_999L));

        assertThat(found).extracting(KnowledgePost::id).containsExactly(901L);
        assertThat(found.get(0).tags()).containsExactly("food");

        assertThat(store.loadPublishedPostsByIds(List.of())).isEmpty();
    }

    @Test
    @DisplayName("帖子：findPublishedPost 只返回可见行，草稿/软删/不存在均为空")
    void findPublishedPostFiltersInvisible() {
        insertPost(
                901,
                "可见帖子",
                "正文B",
                "[\"food\"]",
                "published",
                Instant.parse("2026-01-03T00:00:00Z"),
                null);
        insertPost(903, "草稿", "正文D", "[]", "draft", null, null);
        insertPost(
                904,
                "已删",
                "正文E",
                "[]",
                "published",
                Instant.parse("2026-01-04T00:00:00Z"),
                Instant.now());

        KnowledgePost visible = store.findPublishedPost(901L).orElseThrow();
        assertThat(visible.title()).isEqualTo("可见帖子");
        assertThat(visible.content()).isEqualTo("正文B");
        assertThat(visible.tags()).containsExactly("food");

        assertThat(store.findPublishedPost(903L)).isEmpty();
        assertThat(store.findPublishedPost(904L)).isEmpty();
        assertThat(store.findPublishedPost(9_999L)).isEmpty();
    }

    private void insertCity(long id, String slug, String name, Instant deletedAt) {
        jdbc.update(
                "INSERT INTO cities (id, slug, name, name_en, status, deleted_at) VALUES (?, ?, ?, NULL, 'active', ?)",
                id,
                slug,
                name,
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }

    /** 插入一条景点；测试行使用固定 ID 段，created_at / updated_at / version 交给数据库默认值。 */
    private void insertAttraction(
            long id,
            String slug,
            String name,
            double rating,
            long cityId,
            String status,
            Instant deletedAt) {
        jdbc.update(
                """
                INSERT INTO attractions
                    (id, slug, name, name_en, summary, description, cover_image_url, city_id,
                     topic, rating, address, opening_hours, ticket_price, booking_url, status,
                     featured_rank, deleted_at)
                VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
                """,
                id,
                slug,
                name,
                name + "的摘要",
                name + "的正文",
                "/attractions/attraction-1.jpg",
                cityId,
                "history",
                BigDecimal.valueOf(rating),
                "测试地址",
                "09:00-18:00",
                "免费",
                "https://example.com/" + slug,
                status,
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }

    /** 插入一条帖子；tags 以 JSON 数组字符串写入，时间为可空参数。 */
    private void insertPost(
            long id,
            String title,
            String content,
            String tagsJson,
            String status,
            Instant publishedAt,
            Instant deletedAt) {
        jdbc.update(
                """
                INSERT INTO posts
                    (id, author_id, title, content, cover_image, tags, status, published_at, deleted_at)
                VALUES (?, 1, ?, ?, NULL, ?, ?, ?, ?)
                """,
                id,
                title,
                content,
                tagsJson,
                status,
                publishedAt == null ? null : Timestamp.from(publishedAt),
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }
}
