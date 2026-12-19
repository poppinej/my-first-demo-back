package com.learn.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI 助手配置。
 *
 * <p>访问密钥只有唯一来源：环境变量 {@code AI_API_KEY}。缺失或空白时构造失败、应用启动失败，不会退化成占位值或内置默认值。
 *
 * <p>校验写在构造器里而不是 Bean Validation：绑定校验失败时 Spring Boot 的失败分析器会把被拒绝的原始值打印进启动日志，等于把访问密钥写进日志。
 *
 * @param apiKey 模型服务访问密钥
 * @param contextWindowSize 每次调用送入模型的最近消息条数上限
 * @param ragEnabled 是否启用平台知识检索增强
 * @param ragTopK 每次语义检索取回的至多条目数
 * @param ragSimilarityThreshold 检索结果的最低相似度阈值
 * @param ragMaxItemChars 单条知识资料的最大字符数（按 code point）
 * @param ragMaxTotalChars 知识资料块的最大总字符数（按 code point）
 */
@ConfigurationProperties(prefix = "app.assistant")
public record AssistantProperties(
        String apiKey,
        @DefaultValue("20") int contextWindowSize,
        @DefaultValue("true") boolean ragEnabled,
        @DefaultValue("5") int ragTopK,
        @DefaultValue("0.5") double ragSimilarityThreshold,
        @DefaultValue("800") int ragMaxItemChars,
        @DefaultValue("3000") int ragMaxTotalChars) {

    public AssistantProperties {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("AI 模型访问密钥缺失，应用拒绝启动");
        }
        if (contextWindowSize < 1) {
            throw new IllegalArgumentException("AI 助手上下文窗口大小不能小于 1，应用拒绝启动");
        }
        if (ragTopK < 1 || ragTopK > 20) {
            throw new IllegalArgumentException("AI 助手知识检索条数 ragTopK 必须在 1 到 20 之间，应用拒绝启动");
        }
        if (Double.isNaN(ragSimilarityThreshold)
                || Double.isInfinite(ragSimilarityThreshold)
                || ragSimilarityThreshold < 0.0
                || ragSimilarityThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "AI 助手知识检索相似度阈值 ragSimilarityThreshold 必须在 0.0 到 1.0 之间，应用拒绝启动");
        }
        if (ragMaxItemChars < 100 || ragMaxItemChars > 4000) {
            throw new IllegalArgumentException(
                    "AI 助手知识资料单条长度 ragMaxItemChars 必须在 100 到 4000 之间，应用拒绝启动");
        }
        if (ragMaxTotalChars < 500 || ragMaxTotalChars > 20000) {
            throw new IllegalArgumentException(
                    "AI 助手知识资料总长度 ragMaxTotalChars 必须在 500 到 20000 之间，应用拒绝启动");
        }
    }
}
