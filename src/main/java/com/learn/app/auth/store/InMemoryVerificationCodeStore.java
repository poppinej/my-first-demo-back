package com.learn.app.auth.store;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * 进程内验证码槽位。
 *
 * <p>签发、消费与作废都在 {@code compute}/{@code put} 内完成，同一邮箱的并发请求不会出现
 * 「旧码仍可确认」或「同一枚码被确认两次」。进程重启即清空，符合本期内存存储的边界。
 */
@Component
public class InMemoryVerificationCodeStore implements VerificationCodeStore {

    private final ConcurrentHashMap<String, VerificationCodeRecord> codes =
            new ConcurrentHashMap<>();

    /** 最近签发时刻单独保留：码被作废或消费后，冷却仍然有效。 */
    private final ConcurrentHashMap<String, Instant> issuedAt = new ConcurrentHashMap<>();

    @Override
    public void issue(VerificationCodeRecord record) {
        // 整条替换是签发语义的一部分：旧码没有过渡期。
        codes.compute(
                record.email(),
                (email, current) -> {
                    issuedAt.put(email, record.issuedAt());
                    return record;
                });
    }

    @Override
    public boolean issueIfCooldownElapsed(VerificationCodeRecord record, Duration cooldown) {
        AtomicBoolean issued = new AtomicBoolean(false);
        codes.compute(
                record.email(),
                (email, current) -> {
                    Instant last = issuedAt.get(email);
                    if (last != null && last.plus(cooldown).isAfter(record.issuedAt())) {
                        return current;
                    }
                    issuedAt.put(email, record.issuedAt());
                    issued.set(true);
                    return record;
                });
        return issued.get();
    }

    @Override
    public Optional<VerificationCodeRecord> snapshot(String normalizedEmail) {
        return Optional.ofNullable(codes.get(normalizedEmail));
    }

    @Override
    public boolean consume(String normalizedEmail, VerificationCodeRecord expected) {
        AtomicBoolean consumed = new AtomicBoolean(false);
        codes.computeIfPresent(
                normalizedEmail,
                (email, current) -> {
                    // 以码哈希识别「同一枚码」：失败计数会生成新记录，整条 equals 会误判为他人。
                    if (!current.codeHash().equals(expected.codeHash())) {
                        return current;
                    }
                    consumed.set(true);
                    return null;
                });
        return consumed.get();
    }

    @Override
    public void recordFailure(
            String normalizedEmail, VerificationCodeRecord expected, int maxAttempts) {
        codes.computeIfPresent(
                normalizedEmail,
                (email, current) -> {
                    if (!current.codeHash().equals(expected.codeHash())) {
                        return current;
                    }
                    int attemptsUsed = current.attemptsUsed() + 1;
                    if (attemptsUsed >= maxAttempts) {
                        return null;
                    }
                    return new VerificationCodeRecord(
                            current.email(),
                            current.codeHash(),
                            current.expiresAt(),
                            attemptsUsed,
                            current.issuedAt());
                });
    }

    @Override
    public Optional<Instant> lastIssuedAt(String normalizedEmail) {
        return Optional.ofNullable(issuedAt.get(normalizedEmail));
    }
}
