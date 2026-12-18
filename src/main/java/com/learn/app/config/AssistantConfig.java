package com.learn.app.config;

import com.learn.app.service.AssistantModelGateway;
import com.learn.app.service.SpringAiAssistantModelGateway;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 注册 AI 助手配置与模型网关。 */
@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
public class AssistantConfig {

    /** 助手模型网关：从容器中的 {@link ChatModel} 构造，容器内唯一一个 {@link AssistantModelGateway} bean。 */
    @Bean
    public AssistantModelGateway assistantModelGateway(ChatModel chatModel) {
        return new SpringAiAssistantModelGateway(chatModel);
    }
}
