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

/** 验收 auth-email-verification：验证码配置的默认值与非法值拒启。 */
class VerificationPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("未配置时绑定四项默认值")
    void bindsDefaults() {
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    VerificationProperties properties =
                            context.getBean(VerificationProperties.class);

                    assertThat(properties.codeTtl()).isEqualTo(Duration.ofMinutes(15));
                    assertThat(properties.resendCooldown()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(properties.maxAttempts()).isEqualTo(5);
                    assertThat(properties.mailboxCapacity()).isEqualTo(50);
                });
    }

    @Test
    @DisplayName("显式配置覆盖默认值")
    void bindsOverrides() {
        runner.withPropertyValues(
                        "app.auth.verification.code-ttl=5m",
                        "app.auth.verification.resend-cooldown=30s",
                        "app.auth.verification.max-attempts=3",
                        "app.auth.verification.mailbox-capacity=10")
                .run(
                        context -> {
                            VerificationProperties properties =
                                    context.getBean(VerificationProperties.class);

                            assertThat(properties.codeTtl()).isEqualTo(Duration.ofMinutes(5));
                            assertThat(properties.resendCooldown())
                                    .isEqualTo(Duration.ofSeconds(30));
                            assertThat(properties.maxAttempts()).isEqualTo(3);
                            assertThat(properties.mailboxCapacity()).isEqualTo(10);
                        });
    }

    @Test
    @DisplayName("校验次数上限小于 1 时上下文启动失败")
    void rejectsNonPositiveMaxAttempts() {
        runner.withPropertyValues("app.auth.verification.max-attempts=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("发件箱容量小于 1 时上下文启动失败")
    void rejectsNonPositiveMailboxCapacity() {
        runner.withPropertyValues("app.auth.verification.mailbox-capacity=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("有效期为非正数时构造失败")
    void rejectsNonPositiveTtl() {
        assertThatThrownBy(
                        () ->
                                new VerificationProperties(
                                        Duration.ZERO, Duration.ofSeconds(60), 5, 50))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Configuration
    @EnableConfigurationProperties(VerificationProperties.class)
    static class PropertiesConfig {}
}
