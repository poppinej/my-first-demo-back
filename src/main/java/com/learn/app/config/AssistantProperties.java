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
 */
@ConfigurationProperties(prefix = "app.assistant")
public record AssistantProperties(String apiKey, @DefaultValue("20") int contextWindowSize) {

    public AssistantProperties {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("AI 模型访问密钥缺失，应用拒绝启动");
        }
        if (contextWindowSize < 1) {
            throw new IllegalArgumentException("AI 助手上下文窗口大小不能小于 1，应用拒绝启动");
        }
    }
}
