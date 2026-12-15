package com.learn.app.mcp;

/** get_local_info 工具的返回结构；字段集合固定为五个，避免暴露其他本机信息。 */
public record LocalInfoResult(
        String message, String hostname, String os, String javaVersion, String serverTime) {}
