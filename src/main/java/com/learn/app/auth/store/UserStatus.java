package com.learn.app.auth.store;

/** 账号状态；与 auth-api 的 status 取值一一对应。 */
public enum UserStatus {
    ACTIVE,
    EMAIL_UNVERIFIED,
    LOCKED,
    DELETED
}
