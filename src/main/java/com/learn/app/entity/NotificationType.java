package com.learn.app.entity;

/** 通知事件类型：对外取值与 {@code ck_notifications_type} 的允许集合一致。 */
public enum NotificationType {
    POST_VOTE("post_vote"),
    POST_COMMENT("post_comment"),
    COMMENT_REPLY("comment_reply"),
    POST_COLLECT("post_collect");

    private final String code;

    NotificationType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 未定义取值返回 {@code null}，由调用方决定报错口径。 */
    public static NotificationType fromCode(String code) {
        for (NotificationType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
