package com.learn.app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 投票请求：{@code type} 只接受 {@code up} 与 {@code down}。
 *
 * <p>用 {@code @Pattern} 而不是枚举入参：非法取值要在参数解析阶段变成 {@code 400} + {@code data.fields[].field = type}，
 * 而不是到业务层抛一个说不清的错误（spec「未定义的投票取值」）。
 */
public record VoteRequest(
        @NotBlank(message = "投票类型不能为空") @Pattern(regexp = "up|down", message = "投票类型只能是 up 或 down")
                String type) {}
