package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收城市选项的空集语义。
 *
 * <p>删空城市表会破坏同类其他用例的种子基线，因此独立成类；{@code DatabaseReset} 会在每个测试类前重建库， 本类清空操作不影响其他测试类。
 */
@SpringBootTest
class JpaCityStoreEmptyTest {

    @Autowired private CityStore store;

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("城市表为空时返回空列表而非 null")
    void returnsEmptyWhenNoCities() {
        jdbc.update("DELETE FROM cities");

        assertThat(store.listOptions()).isEmpty();
    }
}
