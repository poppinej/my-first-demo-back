package com.learn.app.auth.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 非 dev 环境的占位投递通道。
 *
 * <p>生产邮件通道不在本期范围内：这里只记一条不含验证码的固定日志，保证「日志不得含明文」的规格在 任何 profile 下都成立。
 */
@Component
@Profile("!dev")
public class NoopVerificationMailSender implements VerificationMailSender {

    private static final Logger log = LoggerFactory.getLogger(NoopVerificationMailSender.class);

    @Override
    public void send(String email, String code) {
        log.info("验证码邮件通道未配置（非 dev 环境），已跳过投递：{}", email);
    }
}
