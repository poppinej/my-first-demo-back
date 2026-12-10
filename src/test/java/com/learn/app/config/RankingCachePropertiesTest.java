package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** 验收 attractions-catalog 缓存窗口：排行榜缓存的开关与 TTL 绑定、非法值拒启。 */
class RankingCachePropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("未配置时默认启用缓存且 TTL 为 5 分钟")
    void bindsDefaults() {
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    RankingCacheProperties properties =
                            context.getBean(RankingCacheProperties.class);

                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.ttl()).isEqualTo(Duration.ofMinutes(5));
                });
    }

    @Test
    @DisplayName("显式配置覆盖开关与 TTL")
    void bindsOverrides() {
        runner.withPropertyValues("app.ranking-cache.enabled=false", "app.ranking-cache.ttl=90s")
                .run(
                        context -> {
                            RankingCacheProperties properties =
                                    context.getBean(RankingCacheProperties.class);

                            assertThat(properties.enabled()).isFalse();
                            assertThat(properties.ttl()).isEqualTo(Duration.ofSeconds(90));
                        });
    }

    @Test
    @DisplayName("TTL 缺失或非正数时构造失败")
    void rejectsNonPositiveTtl() {
        assertThatThrownBy(() -> new RankingCacheProperties(true, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RankingCacheProperties(true, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Configuration
    @EnableConfigurationProperties(RankingCacheProperties.class)
    static class PropertiesConfig {}
}
