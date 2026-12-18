package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Spring AI 模型网关验收：角色逐条映射为 Spring AI 消息、首条为 system、流式文本增量返回。
 *
 * <p>不访问真实模型：用记录型假 {@link ChatModel} 捕获入参并返回确定性的流。
 */
class SpringAiAssistantModelGatewayTest {

    @Test
    @DisplayName(
            "角色映射：SYSTEM/USER/ASSISTANT 依次映射为 SystemMessage/UserMessage/AssistantMessage 且保持顺序")
    void mapsRolesToSpringAiMessagesInOrder() {
        RecordingChatModel chatModel = new RecordingChatModel("你", "好");
        SpringAiAssistantModelGateway gateway = new SpringAiAssistantModelGateway(chatModel);

        List<String> chunks =
                gateway.stream(
                                List.of(
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.SYSTEM, "系统提示"),
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.USER, "第一问"),
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.ASSISTANT, "先答"),
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.USER, "第二问")))
                        .collectList()
                        .block();

        assertThat(chunks).containsExactly("你", "好");
        assertThat(chatModel.streamCalls()).isEqualTo(1);
        assertThat(chatModel.callCalls()).isZero();
        List<Message> instructions = chatModel.lastInstructions();
        assertThat(instructions).hasSize(4);
        assertThat(instructions.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(instructions.get(0).getMessageType()).isEqualTo(MessageType.SYSTEM);
        assertThat(instructions.get(0).getText()).isEqualTo("系统提示");
        assertThat(instructions.get(1)).isInstanceOf(UserMessage.class);
        assertThat(instructions.get(1).getMessageType()).isEqualTo(MessageType.USER);
        assertThat(instructions.get(1).getText()).isEqualTo("第一问");
        assertThat(instructions.get(2)).isInstanceOf(AssistantMessage.class);
        assertThat(instructions.get(2).getMessageType()).isEqualTo(MessageType.ASSISTANT);
        assertThat(instructions.get(2).getText()).isEqualTo("先答");
        assertThat(instructions.get(3)).isInstanceOf(UserMessage.class);
        assertThat(instructions.get(3).getMessageType()).isEqualTo(MessageType.USER);
        assertThat(instructions.get(3).getText()).isEqualTo("第二问");
    }

    @Test
    @DisplayName("流式返回：首条为 SYSTEM 的完整消息送入 ChatModel，并返回流文本增量")
    void streamsContentFromChatModelWithSystemFirst() {
        RecordingChatModel chatModel = new RecordingChatModel("你好，", "旅行者");
        SpringAiAssistantModelGateway gateway = new SpringAiAssistantModelGateway(chatModel);

        List<String> chunks =
                gateway.stream(
                                List.of(
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.SYSTEM,
                                                AssistantPrompts.SYSTEM_PROMPT),
                                        new AssistantPromptMessage(
                                                AssistantPromptMessage.Role.USER, "你好")))
                        .collectList()
                        .block();

        assertThat(chunks).containsExactly("你好，", "旅行者");
        assertThat(String.join("", chunks)).isEqualTo("你好，旅行者");
        assertThat(chatModel.callCalls()).isZero();
        List<Message> instructions = chatModel.lastInstructions();
        assertThat(instructions).hasSize(2);
        assertThat(instructions.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(instructions.get(0).getMessageType()).isEqualTo(MessageType.SYSTEM);
        assertThat(instructions.get(0).getText()).isEqualTo(AssistantPrompts.SYSTEM_PROMPT);
        assertThat(instructions.get(1)).isInstanceOf(UserMessage.class);
        assertThat(instructions.get(1).getText()).isEqualTo("你好");
    }

    /** 记录入参并返回确定性流的假 {@link ChatModel}：调用 {@code call(Prompt)} 直接失败。 */
    private static final class RecordingChatModel implements ChatModel {

        private final List<String> chunks;
        private final List<Prompt> streamPrompts = new ArrayList<>();
        private final List<Prompt> callPrompts = new ArrayList<>();

        private RecordingChatModel(String... chunks) {
            this.chunks = List.of(chunks);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            callPrompts.add(prompt);
            throw new AssertionError("网关应使用流式接口，不应调用 call(Prompt)");
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            streamPrompts.add(prompt);
            return Flux.fromIterable(chunks)
                    .map(
                            chunk ->
                                    new ChatResponse(
                                            List.of(new Generation(new AssistantMessage(chunk)))));
        }

        private int callCalls() {
            return callPrompts.size();
        }

        private int streamCalls() {
            return streamPrompts.size();
        }

        private List<Message> lastInstructions() {
            assertThat(streamPrompts).isNotEmpty();
            return streamPrompts.get(streamPrompts.size() - 1).getInstructions();
        }
    }
}
