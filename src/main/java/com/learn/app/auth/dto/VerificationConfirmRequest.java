package com.learn.app.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 确认验证码的请求体。
 *
 * <p>只校验「字段是否缺失」：邮箱格式与码的形态由服务层统一收敛为同一个失败，避免「格式错误」与「码错误」 给出可区分的响应。
 */
public record VerificationConfirmRequest(
        @NotBlank(message = "请输入邮箱") String email, @NotBlank(message = "请输入验证码") String code) {}
