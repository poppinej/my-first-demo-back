package com.learn.app.entity;

/** 帖子状态：对外用小写取值，实体与 DTO 之间靠 {@link #code()} 转换。 */
public enum PostStatus {
    DRAFT("draft"),
    PUBLISHED("published");

    private final String code;

    PostStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按对外取值查找状态；未知取值返回 {@code null}，由调用方决定如何拒绝。 */
    public static PostStatus fromCode(String code) {
        for (PostStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
