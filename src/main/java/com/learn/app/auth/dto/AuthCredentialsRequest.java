package com.learn.app.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 注册与登录共用的凭证请求体。
 *
 * <p>邮箱格式与长度在服务层按「trim + 小写」后的值校验，这样带首尾空白的输入与规范形式指向同一账号； 密码不做任何改写，首尾空格属于密码本身。
 */
public record AuthCredentialsRequest(
        @NotBlank(message = "请输入邮箱") String email,
        @NotBlank(message = "请输入密码") @Size(min = 8, max = 64, message = "密码长度需为 8-64 个字符")
                String password) {}
