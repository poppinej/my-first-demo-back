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

/** 验收 add-assistant-chat D1 与 add-assistant-rag D8：访问密钥缺失时启动失败，上下文窗口与知识检索配置有默认值且拒绝非法值。 */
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
    @DisplayName("知识检索增强配置默认值：启用、Top-K 5、阈值 0.5、单条 800、总长 3000")
    void defaultsRagSettings() {
        runner.withPropertyValues("app.assistant.api-key=test-key")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            AssistantProperties properties =
                                    context.getBean(AssistantProperties.class);
                            assertThat(properties.ragEnabled()).isTrue();
                            assertThat(properties.ragTopK()).isEqualTo(5);
                            assertThat(properties.ragSimilarityThreshold()).isEqualTo(0.5);
                            assertThat(properties.ragMaxItemChars()).isEqualTo(800);
                            assertThat(properties.ragMaxTotalChars()).isEqualTo(3000);
                        });
    }

    @Test
    @DisplayName("知识检索增强配置可显式覆盖")
    void bindsConfiguredRagSettings() {
        runner.withPropertyValues(
                        "app.assistant.api-key=test-key",
                        "app.assistant.rag-enabled=false",
                        "app.assistant.rag-top-k=8",
                        "app.assistant.rag-similarity-threshold=0.7",
                        "app.assistant.rag-max-item-chars=1200",
                        "app.assistant.rag-max-total-chars=6000")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            AssistantProperties properties =
                                    context.getBean(AssistantProperties.class);
                            assertThat(properties.ragEnabled()).isFalse();
                            assertThat(properties.ragTopK()).isEqualTo(8);
                            assertThat(properties.ragSimilarityThreshold()).isEqualTo(0.7);
                            assertThat(properties.ragMaxItemChars()).isEqualTo(1200);
                            assertThat(properties.ragMaxTotalChars()).isEqualTo(6000);
                        });
    }

    @Test
    @DisplayName("知识检索增强配置的合法边界值可接受")
    void acceptsRagBoundaryValues() {
        AssistantProperties lower = properties(true, 1, 0.0, 100, 500);
        AssistantProperties upper = properties(true, 20, 1.0, 4000, 20000);

        assertThat(lower.ragTopK()).isEqualTo(1);
        assertThat(lower.ragSimilarityThreshold()).isZero();
        assertThat(lower.ragMaxItemChars()).isEqualTo(100);
        assertThat(lower.ragMaxTotalChars()).isEqualTo(500);
        assertThat(upper.ragTopK()).isEqualTo(20);
        assertThat(upper.ragSimilarityThreshold()).isEqualTo(1.0);
        assertThat(upper.ragMaxItemChars()).isEqualTo(4000);
        assertThat(upper.ragMaxTotalChars()).isEqualTo(20000);
    }

    @Test
    @DisplayName("Top-K 越界（0 或 21）时拒绝")
    void rejectsRagTopKOutOfRange() {
        assertThatThrownBy(() -> properties(true, 0, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragTopK");
        assertThatThrownBy(() -> properties(true, 21, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragTopK");
    }

    @Test
    @DisplayName("相似度阈值越界（-0.1 / 1.1 / NaN）时拒绝")
    void rejectsRagSimilarityThresholdOutOfRange() {
        for (double threshold : new double[] {-0.1, 1.1, Double.NaN}) {
            assertThatThrownBy(() -> properties(true, 5, threshold, 800, 3000))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("ragSimilarityThreshold");
        }
    }

    @Test
    @DisplayName("资料单条长度越界（99 / 4001）时拒绝")
    void rejectsRagMaxItemCharsOutOfRange() {
        assertThatThrownBy(() -> properties(true, 5, 0.5, 99, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragMaxItemChars");
        assertThatThrownBy(() -> properties(true, 5, 0.5, 4001, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragMaxItemChars");
    }

    @Test
    @DisplayName("资料总长度越界（499 / 20001）时拒绝")
    void rejectsRagMaxTotalCharsOutOfRange() {
        assertThatThrownBy(() -> properties(true, 5, 0.5, 800, 499))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragMaxTotalChars");
        assertThatThrownBy(() -> properties(true, 5, 0.5, 800, 20001))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ragMaxTotalChars");
    }

    @Test
    @DisplayName("越界的知识检索配置通过环境变量绑定到上下文时启动失败")
    void failsFastWhenRagSettingsOutOfRangeThroughBinding() {
        runner.withPropertyValues("app.assistant.api-key=test-key", "app.assistant.rag-top-k=21")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(
                        "app.assistant.api-key=test-key",
                        "app.assistant.rag-similarity-threshold=1.1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("缺少访问密钥时失败信息不得包含原值")
    void failureMessageDoesNotEchoApiKey() {
        String blankApiKey = " \t ";

        assertThatThrownBy(() -> new AssistantProperties(null, 20, true, 5, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AI 模型访问密钥缺失，应用拒绝启动")
                .hasMessageNotContaining("null");
        assertThatThrownBy(() -> new AssistantProperties(blankApiKey, 20, true, 5, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AI 模型访问密钥缺失，应用拒绝启动")
                .hasMessageNotContaining(blankApiKey);
    }

    @Test
    @DisplayName("直接构造时上下文窗口大小必须不小于 1")
    void rejectsContextWindowSizeBelowOneInConstructor() {
        assertThatThrownBy(() -> new AssistantProperties("test-key", 0, true, 5, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantProperties("test-key", -1, true, 5, 0.5, 800, 3000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AssistantProperties properties(
            boolean ragEnabled,
            int ragTopK,
            double ragSimilarityThreshold,
            int ragMaxItemChars,
            int ragMaxTotalChars) {
        return new AssistantProperties(
                "test-key",
                20,
                ragEnabled,
                ragTopK,
                ragSimilarityThreshold,
                ragMaxItemChars,
                ragMaxTotalChars);
    }

    @Configuration
    @EnableConfigurationProperties(AssistantProperties.class)
    static class PropertiesConfig {}
}
