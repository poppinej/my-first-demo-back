package com.learn.app.service;

/** 模型网关的通用提示词消息：只含角色与正文，屏蔽具体模型适配细节。 */
public record AssistantPromptMessage(Role role, String content) {

    /** 提示词消息角色：系统提示词、用户输入、助手回复。 */
    public enum Role {
        SYSTEM,
        USER,
        ASSISTANT
    }
}
