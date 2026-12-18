package com.learn.app.service;

import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Spring AI 模型网关实现：基于构造注入的 {@link ChatModel} 自建 {@link ChatClient}。
 *
 * <p>刻意不注入容器里的全局 {@code ChatClient.Builder}：应用中的 MCP 工具回调会被自动挂到该 Builder 上，
 * 而规格要求模型调用不得附带任何工具定义。自建客户端不读取全局工具回调，行为确定且可审查。
 */
public class SpringAiAssistantModelGateway implements AssistantModelGateway {

    private final ChatClient chatClient;

    public SpringAiAssistantModelGateway(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public Flux<String> stream(List<AssistantPromptMessage> messages) {
        List<Message> springMessages =
                messages.stream().map(SpringAiAssistantModelGateway::toSpringMessage).toList();
        return chatClient.prompt(new Prompt(springMessages)).stream().content();
    }

    private static Message toSpringMessage(AssistantPromptMessage message) {
        return switch (message.role()) {
            case SYSTEM -> new SystemMessage(message.content());
            case USER -> new UserMessage(message.content());
            case ASSISTANT -> new AssistantMessage(message.content());
        };
    }
}
