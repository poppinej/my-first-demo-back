package com.learn.app.entity;

/** 城市状态：{@code active} 可运营，{@code disabled} 预留（首期不参与查询）。 */
public enum CityStatus {
    ACTIVE("active"),
    DISABLED("disabled");

    private final String code;

    CityStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按对外取值查找状态；未知取值返回 {@code null}，由调用方决定如何拒绝。 */
    public static CityStatus fromCode(String code) {
        for (CityStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }
}
