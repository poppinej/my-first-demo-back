package com.learn.app.auth;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 注册认证配置；时间源沿用 {@code com.learn.app.config.ClockConfig} 的 {@code clock}。 */
@Configuration
@EnableConfigurationProperties({AuthProperties.class, VerificationProperties.class})
public class AuthConfig {}
