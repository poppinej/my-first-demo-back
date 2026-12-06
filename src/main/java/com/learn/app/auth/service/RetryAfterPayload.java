package com.learn.app.auth.service;

/** 锁定响应的 {@code data}：距解锁的剩余秒数，取值 1–900。 */
public record RetryAfterPayload(int retryAfterSeconds) {}
