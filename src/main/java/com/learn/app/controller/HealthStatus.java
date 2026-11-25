package com.learn.app.controller;

/** 健康检查的载荷：后续接入就绪探针时，只需在此扩展字段。 */
public record HealthStatus(String status, String app, String version) {}
