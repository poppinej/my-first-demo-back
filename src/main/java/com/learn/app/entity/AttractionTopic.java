package com.learn.app.entity;

/** 景点主题：与前端筛选选项同口径的小写 kebab-case 取值。 */
public enum AttractionTopic {
    HISTORY("history"),
    NATURE("nature"),
    CITY_WALK("city-walk"),
    FOOD("food");

    private final String code;

    AttractionTopic(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按对外取值查找主题；未知取值返回 {@code null}，由调用方决定如何拒绝。 */
    public static AttractionTopic fromCode(String code) {
        for (AttractionTopic topic : values()) {
            if (topic.code.equals(code)) {
                return topic;
            }
        }
        return null;
    }
}
