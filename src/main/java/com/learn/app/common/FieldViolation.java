package com.learn.app.common;

/** 单个字段的校验失败信息，出现在统一响应体的 data 中。 */
public record FieldViolation(String field, String message) {}
