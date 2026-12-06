package com.learn.app.auth;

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

/** 验收 auth-api：签名密钥缺失时启动失败，其余配置有可用默认值。 */
class AuthPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("缺少签名密钥时上下文启动失败")
    void failsFastWithoutJwtSecret() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("签名密钥短于 32 字节时上下文启动失败")
    void failsFastWithShortJwtSecret() {
        runner.withPropertyValues("app.auth.jwt-secret=too-short-for-hs256")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("提供密钥后按时长与锁定默认值绑定")
    void bindsDefaults() {
        runner.withPropertyValues("app.auth.jwt-secret=unit-test-secret-0123456789abcdef")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            AuthProperties properties = context.getBean(AuthProperties.class);
                            assertThat(properties.accessTtl()).isEqualTo(Duration.ofMinutes(15));
                            assertThat(properties.refreshTtl()).isEqualTo(Duration.ofDays(7));
                            assertThat(properties.unverifiedGrace()).isEqualTo(Duration.ofDays(7));
                            assertThat(properties.lockThreshold()).isEqualTo(5);
                            assertThat(properties.lockDuration()).isEqualTo(Duration.ofMinutes(15));
                        });
    }

    @Configuration
    @EnableConfigurationProperties(AuthProperties.class)
    static class PropertiesConfig {}

    @Test
    @DisplayName("密钥不合规时失败信息不得包含密钥原文")
    void failureMessageDoesNotLeakSecret() {
        String secret = "too-short-but-memorable";

        assertThatThrownBy(
                        () ->
                                new AuthProperties(
                                        secret,
                                        Duration.ofMinutes(15),
                                        Duration.ofDays(7),
                                        Duration.ofDays(7),
                                        5,
                                        Duration.ofMinutes(15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(secret);
    }
}
