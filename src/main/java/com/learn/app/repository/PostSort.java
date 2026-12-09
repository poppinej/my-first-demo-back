package com.learn.app.repository;

/** 公开列表的排序键，取值与 {@code sort} 查询参数一一对应（design D5）。 */
public enum PostSort {
    LATEST("latest"),
    UP_VOTES("upvotes"),
    COMMENTS("comments");

    private final String code;

    PostSort(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 查询参数到枚举；controller 已用 {@code @Pattern} 挡住其他取值，未命中返回 {@code null}。 */
    public static PostSort fromCode(String code) {
        for (PostSort sort : values()) {
            if (sort.code.equals(code)) {
                return sort;
            }
        }
        return null;
    }
}
