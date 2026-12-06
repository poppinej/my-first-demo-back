package com.learn.app.auth.dev;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * dev 种子账号配置。只在 {@code dev} profile 下被绑定与使用。
 *
 * <p>默认口令是公开的本地开发口令，不属于凭据；生产环境没有 dev profile，取不到该值。
 *
 * @param email 种子账号邮箱，落库前会做 trim + 小写归一
 * @param password 种子账号明文口令，只写入存储的慢哈希，永不出现在日志里
 */
@ConfigurationProperties(prefix = "app.auth.dev-seed")
public record DevSeedAccountProperties(
        @DefaultValue("demo@example.com") String email,
        @DefaultValue("Password123") String password) {}
