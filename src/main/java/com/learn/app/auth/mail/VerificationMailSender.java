package com.learn.app.auth.mail;

/**
 * 验证码投递通道。
 *
 * <p>明文只在这里离开服务：dev 由发件箱实现，其余环境由 {@code Noop} 实现。实现方 MUST NOT 把 验证码明文写进日志。
 */
public interface VerificationMailSender {

    /** 把 {@code code} 发往 {@code email}；调用方保证两者都已规范化。 */
    void send(String email, String code);
}
