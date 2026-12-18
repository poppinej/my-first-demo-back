package com.learn.app.service;

import java.util.List;
import reactor.core.publisher.Flux;

/** 模型网关：把完整提示词消息列表转换为增量文本流，屏蔽底层模型适配与工具装配。 */
public interface AssistantModelGateway {

    /**
     * 按给定消息列表发起一次流式对话。
     *
     * @param messages 首项为系统提示词、其后为按时间正序排列的窗口消息
     * @return 增量文本流（每个元素是一段新文本，可能为空串）
     */
    Flux<String> stream(List<AssistantPromptMessage> messages);
}
