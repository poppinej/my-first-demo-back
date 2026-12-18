package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** 验收 add-assistant-chat D1：访问密钥缺失时启动失败，上下文窗口有默认值且拒绝非法值。 */
class AssistantPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("缺少访问密钥时上下文启动失败")
    void failsFastWithoutApiKey() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("访问密钥为空白时上下文启动失败")
    void failsFastWithBlankApiKey() {
        runner.withPropertyValues("app.assistant.api-key=   ")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("提供密钥后上下文窗口大小默认为 20")
    void defaultsContextWindowSizeTo20() {
        runner.withPropertyValues("app.assistant.api-key=test-key")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            AssistantProperties properties =
                                    context.getBean(AssistantProperties.class);
                            assertThat(properties.apiKey()).isEqualTo("test-key");
                            assertThat(properties.contextWindowSize()).isEqualTo(20);
                        });
    }

    @Test
    @DisplayName("上下文窗口大小可显式配置")
    void bindsConfiguredContextWindowSize() {
        runner.withPropertyValues(
                        "app.assistant.api-key=test-key", "app.assistant.context-window-size=5")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(
                                            context.getBean(AssistantProperties.class)
                                                    .contextWindowSize())
                                    .isEqualTo(5);
                        });
    }

    @Test
    @DisplayName("上下文窗口大小小于 1 时上下文启动失败")
    void failsFastWhenContextWindowSizeBelowOne() {
        runner.withPropertyValues(
                        "app.assistant.api-key=test-key", "app.assistant.context-window-size=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("缺少访问密钥时失败信息不得包含原值")
    void failureMessageDoesNotEchoApiKey() {
        String blankApiKey = " \t ";

        assertThatThrownBy(() -> new AssistantProperties(null, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AI 模型访问密钥缺失，应用拒绝启动")
                .hasMessageNotContaining("null");
        assertThatThrownBy(() -> new AssistantProperties(blankApiKey, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AI 模型访问密钥缺失，应用拒绝启动")
                .hasMessageNotContaining(blankApiKey);
    }

    @Test
    @DisplayName("直接构造时上下文窗口大小必须不小于 1")
    void rejectsContextWindowSizeBelowOneInConstructor() {
        assertThatThrownBy(() -> new AssistantProperties("test-key", 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantProperties("test-key", -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Configuration
    @EnableConfigurationProperties(AssistantProperties.class)
    static class PropertiesConfig {}
}
