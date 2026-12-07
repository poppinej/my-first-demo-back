package com.learn.app.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 邮箱验证码配置。
 *
 * <p>四项都有可用的默认值：验证码有效期 15 分钟、重发冷却 60 秒、同一枚码最多校验 5 次、dev 发件箱保留 50 封。
 * 范围类约束写在构造器里，非法值直接让应用启动失败，而不是在运行期把 0 次上限之类的值当成「永不锁定」。
 *
 * @param codeTtl 验证码有效期，必须为正
 * @param resendCooldown 同一邮箱两次签发的冷却时长，必须为正
 * @param maxAttempts 同一枚码允许的错误次数上限，达到即作废，至少为 1
 * @param mailboxCapacity dev 发件箱保留的邮件数上限，至少为 1
 */
@ConfigurationProperties(prefix = "app.auth.verification")
public record VerificationProperties(
        @DefaultValue("15m") Duration codeTtl,
        @DefaultValue("60s") Duration resendCooldown,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("50") int mailboxCapacity) {

    public VerificationProperties {
        if (codeTtl == null || codeTtl.isZero() || codeTtl.isNegative()) {
            throw new IllegalArgumentException("验证码有效期必须为正数");
        }
        if (resendCooldown == null || resendCooldown.isZero() || resendCooldown.isNegative()) {
            throw new IllegalArgumentException("重发冷却必须为正数");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("校验次数上限至少为 1");
        }
        if (mailboxCapacity < 1) {
            throw new IllegalArgumentException("发件箱容量至少为 1");
        }
    }
}
