package com.learn.app.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** 重发验证码的请求体；邮箱格式由服务层归一后判定，这里只拦缺失。 */
public record VerificationResendRequest(@NotBlank(message = "请输入邮箱") String email) {}
