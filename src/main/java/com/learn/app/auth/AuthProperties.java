package com.learn.app.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 认证相关配置。
 *
 * <p>签名密钥只有唯一来源：环境变量 {@code AUTH_JWT_SECRET}。缺失或短于 32 字节（HS256 下限）时 构造失败、应用启动失败，不会退化成随机密钥或内置默认值。
 *
 * <p>校验写在构造器里而不是 Bean Validation：绑定校验失败时 Spring Boot 的失败分析器会把被拒绝的 原始值打印进启动日志，等于把签名密钥写进日志。
 *
 * @param jwtSecret access token 的 HS256 签名密钥
 * @param accessTtl access token 有效期
 * @param refreshTtl refresh token 有效期
 * @param unverifiedGrace 未验证账号的宽限期
 * @param lockThreshold 连续失败多少次后锁定
 * @param lockDuration 锁定时长
 */
@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(
        String jwtSecret,
        @DefaultValue("15m") Duration accessTtl,
        @DefaultValue("7d") Duration refreshTtl,
        @DefaultValue("7d") Duration unverifiedGrace,
        @DefaultValue("5") int lockThreshold,
        @DefaultValue("15m") Duration lockDuration) {

    /** 与 HS256 的 256 位下限一致。 */
    private static final int MIN_SECRET_BYTES = 32;

    public AuthProperties {
        if (jwtSecret == null
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT 签名密钥缺失或少于 32 字节，应用拒绝启动");
        }
    }
}
