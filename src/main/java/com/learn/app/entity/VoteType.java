package com.learn.app.entity;

/** 投票取值：对外用 {@code up} / {@code down}，实体与 DTO 之间靠 {@link #code()} 转换。 */
public enum VoteType {
    UP("up"),
    DOWN("down");

    private final String code;

    VoteType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按对外取值查找；未知取值返回 {@code null}，由调用方决定如何拒绝。 */
    public static VoteType fromCode(String code) {
        for (VoteType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
