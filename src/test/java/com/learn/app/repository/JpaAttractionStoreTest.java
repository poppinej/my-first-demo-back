package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.controller.AttractionSummaryDTO;
import com.learn.app.dto.AttractionDetailDTO;
import com.learn.app.dto.AttractionListItemDTO;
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
 * 验收 attractions-catalog 的读取路径：可见性、城市/主题过滤、排序与种子完整性。
 *
 * <p>测试库在每个 {@code @SpringBootTest} 类开始前由 {@code support/DatabaseReset} 重建并执行全部迁移， 因此种子数据（5 城市 + 10
 * 景点，ID 段 1–9 / 101–199）是可断言的基线；每个用例前后只清理本类插入的测试专用行（城市与景点均用 ID 段 900–999）， 不触碰种子。
 */
@SpringBootTest
class JpaAttractionStoreTest {

    @Autowired private AttractionStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void removeTestRows() {
        jdbc.update("DELETE FROM attractions WHERE id BETWEEN 90 AND 99 OR id BETWEEN 900 AND 999");
        jdbc.update("DELETE FROM cities WHERE id BETWEEN 900 AND 999");
    }

    @Test
    @DisplayName("只返回已发布且未软删除的景点，draft/archived/软删除不占 limit 名额")
    void listsOnlyPublishedVisible() {
        insertAttraction(900, "draft-top", "草稿满分", 5.0, 1, "history", "draft", null);
        insertAttraction(901, "archived-top", "归档满分", 5.0, 1, "history", "archived", null);
        insertAttraction(902, "deleted-top", "已删满分", 5.0, 1, "history", "published", Instant.now());

        List<AttractionSummaryDTO> top = store.list(8, null, null);

        assertThat(top).hasSize(8);
        assertThat(top)
                .extracting(AttractionSummaryDTO::id)
                .doesNotContain("draft-top", "archived-top", "deleted-top");
        // 不可见行不占名额：若草稿或软删除参与排序，5.0 分都会挤掉种子第 8 名
        assertThat(top.get(7).id()).isEqualTo("nanluoguxiang-hutong");
    }

    @Test
    @DisplayName("按城市 slug 精确过滤，未知城市返回空列表")
    void filtersByCitySlug() {
        assertThat(store.list(8, "beijing", null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly(
                        "forbidden-city-palace", "great-wall-mutianyu", "nanluoguxiang-hutong");

        assertThat(store.list(8, "hangzhou", null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("west-lake-hangzhou");

        assertThat(store.list(8, "atlantis", null)).isEmpty();
    }

    @Test
    @DisplayName("筛选值大小写与空白会被归一化")
    void normalizesFilterValues() {
        assertThat(store.list(8, "  Beijing ", " HISTORY"))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("forbidden-city-palace", "great-wall-mutianyu");
    }

    @Test
    @DisplayName("按主题过滤，城市与主题双条件取交集")
    void filtersByTopic() {
        assertThat(store.list(8, null, "food"))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("chengdu-hotpot-street");

        assertThat(store.list(8, "beijing", "history"))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("forbidden-city-palace", "great-wall-mutianyu");

        // 未知主题按无匹配处理，返回空列表（与旧静态目录的过滤语义一致）
        assertThat(store.list(8, null, "shopping")).isEmpty();
    }

    @Test
    @DisplayName("评分降序；评分相同时按 id 升序稳定")
    void sortsByRatingThenId() {
        assertThat(store.list(2, null, null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("forbidden-city-palace", "terracotta-warriors");

        // 插入一条同分（4.9）但 id 小于种子的 published 景点，必须排在种子同分之前（id ASC 才能解释该顺序）
        insertAttraction(90, "a-early-tie", "先插入的满分候补", 4.9, 1, "history", "published", null);

        assertThat(store.list(3, null, null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("a-early-tie", "forbidden-city-palace", "terracotta-warriors");
    }

    @Test
    @DisplayName("超过 limit 时只保留评分最高的条目，数据不足时返回实际条数")
    void trimsToLimit() {
        assertThat(store.list(1, null, null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("forbidden-city-palace");

        assertThat(store.list(50, null, null)).hasSize(10);
    }

    @Test
    @DisplayName("迁移后种子含 5 城市 / 10 景点，首期字段非空且城市引用全部可解析")
    void seedDataMatchesFirstPhaseFields() {
        Long cities = jdbc.queryForObject("SELECT COUNT(*) FROM cities", Long.class);
        Long attractions = jdbc.queryForObject("SELECT COUNT(*) FROM attractions", Long.class);
        assertThat(cities).isEqualTo(5L);
        assertThat(attractions).isEqualTo(10L);

        // name_en 可空，不参与非空断言；其余首期字段必须有值
        Long blank =
                jdbc.queryForObject(
                        """
                SELECT COUNT(*) FROM attractions
                WHERE name IS NULL OR summary IS NULL OR description IS NULL
                   OR cover_image_url IS NULL OR address IS NULL OR opening_hours IS NULL
                   OR ticket_price IS NULL OR booking_url IS NULL
                """,
                        Long.class);
        assertThat(blank).isZero();

        Long orphans =
                jdbc.queryForObject(
                        """
                SELECT COUNT(*) FROM attractions a
                LEFT JOIN cities c ON a.city_id = c.id
                WHERE c.id IS NULL
                """,
                        Long.class);
        assertThat(orphans).isZero();

        assertThat(store.list(50, null, null))
                .allSatisfy(
                        summary -> {
                            assertThat(summary.name()).isNotBlank();
                            assertThat(summary.imageUrl()).isNotBlank();
                            assertThat(summary.rating()).isBetween(0.0, 5.0);
                            assertThat(summary.url()).isNotBlank();
                        });
    }

    @Test
    @DisplayName("分页查询只计可见条目，切片正确，超出末页返回空")
    void paginatesWithVisibleTotal() {
        insertAttraction(903, "draft-hidden", "草稿占位", 5.0, 1, "history", "draft", null);
        insertAttraction(
                904, "deleted-hidden", "已删占位", 5.0, 1, "history", "published", Instant.now());

        AttractionPage first = store.listPage(1, 4, null, null);
        assertThat(first.total()).isEqualTo(10);
        assertThat(first.items())
                .extracting(AttractionListItemDTO::id)
                .containsExactly(
                        "forbidden-city-palace",
                        "terracotta-warriors",
                        "great-wall-mutianyu",
                        "west-lake-hangzhou");

        AttractionPage second = store.listPage(2, 4, null, null);
        assertThat(second.total()).isEqualTo(10);
        assertThat(second.items())
                .extracting(AttractionListItemDTO::id)
                .containsExactly(
                        "bund-night-walk",
                        "chengdu-panda-base",
                        "huashan-peak",
                        "nanluoguxiang-hutong");

        AttractionPage beyond = store.listPage(9, 4, null, null);
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(10);

        // 草稿与软删除行都不参与排序与计数：高分也不得挤进末页切片
        assertThat(store.listPage(3, 4, null, null).items())
                .extracting(AttractionListItemDTO::id)
                .containsExactly("chengdu-hotpot-street", "shanghai-yuyuan");
    }

    @Test
    @DisplayName("分页列表项随行携带摘要、城市与主题字段")
    void listPageCarriesDisplayFields() {
        AttractionListItemDTO first = store.listPage(1, 1, null, null).items().get(0);

        assertThat(first.id()).isEqualTo("forbidden-city-palace");
        assertThat(first.summary()).isNotBlank();
        assertThat(first.imageUrl()).isNotBlank();
        assertThat(first.citySlug()).isEqualTo("beijing");
        assertThat(first.cityName()).isEqualTo("北京");
        assertThat(first.topic()).isEqualTo("history");
        assertThat(first.url()).isNotBlank();

        AttractionPage food = store.listPage(1, 20, null, "food");
        assertThat(food.total()).isEqualTo(1);
        assertThat(food.items())
                .extracting(AttractionListItemDTO::id)
                .containsExactly("chengdu-hotpot-street");

        // 未知城市与未知主题按无匹配处理，返回空页
        assertThat(store.listPage(1, 20, "atlantis", null).items()).isEmpty();
        assertThat(store.listPage(1, 20, null, "shopping").items()).isEmpty();
    }

    @Test
    @DisplayName("详情按 slug 命中种子，映射完整 13 字段与城市展示信息")
    void findDetailMapsSeedAttraction() {
        AttractionDetailDTO detail = store.findDetail("forbidden-city-palace").orElseThrow();

        assertThat(detail.id()).isEqualTo("forbidden-city-palace");
        assertThat(detail.name()).isEqualTo("故宫博物院");
        assertThat(detail.summary()).isNotBlank();
        assertThat(detail.description()).contains("## 亮点");
        assertThat(detail.imageUrl()).isEqualTo("/attractions/attraction-1.jpg");
        assertThat(detail.rating()).isEqualTo(4.9);
        assertThat(detail.citySlug()).isEqualTo("beijing");
        assertThat(detail.cityName()).isEqualTo("北京");
        assertThat(detail.topic()).isEqualTo("history");
        assertThat(detail.address()).isEqualTo("北京市东城区景山前街4号");
        assertThat(detail.openingHours()).isEqualTo("08:30-17:00（周一闭馆）");
        assertThat(detail.ticketPrice()).isEqualTo("60 元（旺季）");
        assertThat(detail.bookingUrl()).contains("forbidden-city-palace");
    }

    @Test
    @DisplayName("详情对 draft、景点软删、城市软删与未知 slug 返回空")
    void findDetailHidesInvisibleAttractions() {
        insertAttraction(910, "draft-hideout", "草稿藏身处", 4.5, 1, "history", "draft", null);
        insertAttraction(
                911, "deleted-hideout", "已删藏身处", 4.5, 1, "history", "published", Instant.now());
        jdbc.update(
                "INSERT INTO cities (id, slug, name, status, deleted_at) VALUES (902, 'sunken-city', '沉没城市', 'active', CURRENT_TIMESTAMP(3))");
        insertAttraction(912, "city-hidden", "城市已删", 4.5, 902, "history", "published", null);

        assertThat(store.findDetail("draft-hideout")).isEmpty();
        assertThat(store.findDetail("deleted-hideout")).isEmpty();
        assertThat(store.findDetail("city-hidden")).isEmpty();
        assertThat(store.findDetail("atlantis-palace")).isEmpty();
    }

    /** 插入一条景点；测试行使用固定 ID 段，created_at / updated_at / version 交给数据库默认值。 */
    private void insertAttraction(
            long id,
            String slug,
            String name,
            double rating,
            long cityId,
            String topic,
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
                topic,
                BigDecimal.valueOf(rating),
                "测试地址",
                "09:00-18:00",
                "免费",
                "https://example.com/" + slug,
                status,
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }
}
