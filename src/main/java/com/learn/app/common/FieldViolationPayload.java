package com.learn.app.common;

import java.util.List;

/**
 * 参数校验失败的 data 载荷。
 *
 * <p>唯一键为 {@code fields}，便于前端按字段标红；错误项数组不再直接作为 data。
 */
public record FieldViolationPayload(List<FieldViolation> fields) {}
