package com.learn.app.entity;

/** 景点状态：{@code draft} / {@code published} / {@code archived}，只有 published 对外可见。 */
public enum AttractionStatus {
    DRAFT("draft"),
    PUBLISHED("published"),
    ARCHIVED("archived");

    private final String code;

    AttractionStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按对外取值查找状态；未知取值返回 {@code null}，由调用方决定如何拒绝。 */
    public static AttractionStatus fromCode(String code) {
        for (AttractionStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
