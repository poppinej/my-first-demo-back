package com.learn.app.auth.store;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * 验证码槽位：每个规范化邮箱最多一枚有效码。
 *
 * <p>接口只暴露原子操作。调用方负责慢哈希（锁外计算），存储层只做身份比对与替换， 避免一次哈希把同一邮箱的所有验证请求串行化。
 */
public interface VerificationCodeStore {

    /** 整条替换：签发新码后，此前未使用的码立即失效。 */
    void issue(VerificationCodeRecord record);

    /**
     * 原子地「检查冷却 + 签发新码」：冷却未满时返回 {@code false} 并保持现状，调用方不得发信。
     *
     * <p>慢哈希由调用方在锁外完成；这里只做时刻比较与替换，并发重发最多只有一次能返回 {@code true}。
     */
    boolean issueIfCooldownElapsed(VerificationCodeRecord record, Duration cooldown);

    /** 读取当前记录；没有有效槽位时为空。 */
    Optional<VerificationCodeRecord> snapshot(String normalizedEmail);

    /**
     * 仅当槽位仍是 {@code expected} 时移除并返回 {@code true}。
     *
     * <p>并发下最多只有一个调用能看到 {@code true}，保证一枚码只能成功确认一次。
     */
    boolean consume(String normalizedEmail, VerificationCodeRecord expected);

    /**
     * 仍是同一条记录时把已用次数加一；达到 {@code maxAttempts} 时直接作废。
     *
     * <p>传入旧记录不会影响新签发的码。
     */
    void recordFailure(String normalizedEmail, VerificationCodeRecord expected, int maxAttempts);

    /** 最近一次签发时刻；独立于槽位生命周期，作废或消费不会解除冷却。 */
    Optional<Instant> lastIssuedAt(String normalizedEmail);
}
