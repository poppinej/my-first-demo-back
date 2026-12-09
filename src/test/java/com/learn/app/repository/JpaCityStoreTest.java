package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.dto.CityOptionDTO;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收城市选项读取路径：只含启用且未软删除的城市，按主键升序。
 *
 * <p>种子基线为 5 城市（ID 1–5）；测试专用行使用 ID 段 900–999，用例前清理。
 */
@SpringBootTest
class JpaCityStoreTest {

    @Autowired private CityStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void removeTestRows() {
        jdbc.update("DELETE FROM cities WHERE id BETWEEN 900 AND 999");
    }

    @Test
    @DisplayName("按主键升序返回 5 个启用城市，字段为 slug 与 name")
    void listsActiveInIdOrder() {
        List<CityOptionDTO> cities = store.listOptions();

        assertThat(cities).hasSize(5);
        assertThat(cities)
                .extracting(CityOptionDTO::slug)
                .containsExactly("beijing", "shanghai", "chengdu", "xian", "hangzhou");
        assertThat(cities.get(0).name()).isEqualTo("北京");
        assertThat(cities.get(4).name()).isEqualTo("杭州");
    }

    @Test
    @DisplayName("disabled 与软删除城市不出现")
    void excludesDisabledAndDeleted() {
        jdbc.update(
                "INSERT INTO cities (id, slug, name, status) VALUES (901, 'testpolis', '测试城', 'disabled')");
        jdbc.update(
                """
                INSERT INTO cities (id, slug, name, status, deleted_at)
                VALUES (902, 'testghost', '幽灵城', 'active', CURRENT_TIMESTAMP(3))
                """);

        assertThat(store.listOptions())
                .extracting(CityOptionDTO::slug)
                .containsExactly("beijing", "shanghai", "chengdu", "xian", "hangzhou");
    }
}
