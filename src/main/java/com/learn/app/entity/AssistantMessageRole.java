package com.learn.app.entity;

/** AI 助手消息角色：对外取值与 {@code ck_assistant_messages_role} 的允许集合一致。 */
public enum AssistantMessageRole {
    USER("user"),
    ASSISTANT("assistant");

    private final String code;

    AssistantMessageRole(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 未定义取值返回 {@code null}，由调用方决定报错口径。 */
    public static AssistantMessageRole fromCode(String code) {
        for (AssistantMessageRole role : values()) {
            if (role.code.equals(code)) {
                return role;
            }
        }
        return null;
    }
}
