package com.learn.app.auth.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-email-verification：单活码槽位的原子替换、一次性消费与失败计数。 */
class InMemoryVerificationCodeStoreTest {

    private static final Instant START = Instant.parse("2026-12-07T00:00:00Z");
    private static final String EMAIL = "user@example.com";
    private static final Duration TTL = Duration.ofMinutes(15);

    private final InMemoryVerificationCodeStore store = new InMemoryVerificationCodeStore();

    private static VerificationCodeRecord record(String codeHash, Instant issuedAt) {
        return new VerificationCodeRecord(EMAIL, codeHash, issuedAt.plus(TTL), 0, issuedAt);
    }

    @Test
    @DisplayName("重复签发只保留最新一条，并刷新签发时刻")
    void issueReplacesPreviousCode() {
        VerificationCodeRecord first = record("hash-first", START);
        VerificationCodeRecord second = record("hash-second", START.plusSeconds(90));

        store.issue(first);
        store.issue(second);

        assertThat(store.snapshot(EMAIL)).contains(second);
        assertThat(store.lastIssuedAt(EMAIL)).contains(second.issuedAt());
    }

    @Test
    @DisplayName("consume 只成功一次，之后槽位为空")
    void consumeSucceedsOnce() {
        VerificationCodeRecord current = record("hash", START);
        store.issue(current);

        assertThat(store.consume(EMAIL, current)).isTrue();
        assertThat(store.consume(EMAIL, current)).isFalse();
        assertThat(store.snapshot(EMAIL)).isEmpty();
    }

    @Test
    @DisplayName("旧记录不能消费新签发的码")
    void staleRecordCannotConsumeNewCode() {
        VerificationCodeRecord old = record("hash-old", START);
        VerificationCodeRecord fresh = record("hash-new", START.plusSeconds(90));
        store.issue(old);
        store.issue(fresh);

        assertThat(store.consume(EMAIL, old)).isFalse();
        assertThat(store.snapshot(EMAIL)).contains(fresh);
    }

    @Test
    @DisplayName("第 5 次失败后作废，但最近签发时刻仍保留，冷却不解除")
    void fifthFailureInvalidatesCodeButKeepsIssueTime() {
        VerificationCodeRecord current = record("hash", START);
        store.issue(current);

        for (int index = 0; index < 5; index++) {
            store.recordFailure(EMAIL, current, 5);
        }

        assertThat(store.snapshot(EMAIL)).isEmpty();
        assertThat(store.lastIssuedAt(EMAIL)).contains(START);
        assertThat(store.consume(EMAIL, current)).isFalse();
    }

    @Test
    @DisplayName("冷却期内无法签发新码，旧码与签发时刻都不变")
    void issueIfCooldownElapsedRejectsWithinCooldown() {
        VerificationCodeRecord first = record("hash-first", START);
        store.issue(first);
        VerificationCodeRecord candidate = record("hash-candidate", START.plusSeconds(30));

        assertThat(store.issueIfCooldownElapsed(candidate, Duration.ofSeconds(60))).isFalse();
        assertThat(store.snapshot(EMAIL)).contains(first);
        assertThat(store.lastIssuedAt(EMAIL)).contains(START);
    }

    @Test
    @DisplayName("冷却结束后签发新码并刷新签发时刻")
    void issueIfCooldownElapsedAcceptsAfterCooldown() {
        VerificationCodeRecord first = record("hash-first", START);
        store.issue(first);
        VerificationCodeRecord candidate = record("hash-candidate", START.plusSeconds(60));

        assertThat(store.issueIfCooldownElapsed(candidate, Duration.ofSeconds(60))).isTrue();
        assertThat(store.snapshot(EMAIL)).contains(candidate);
        assertThat(store.lastIssuedAt(EMAIL)).contains(candidate.issuedAt());
    }

    @Test
    @DisplayName("失败计数只针对同一条记录")
    void failureCountsOnlyAgainstSameRecord() {
        VerificationCodeRecord current = record("hash", START);
        VerificationCodeRecord other = record("hash-other", START);
        store.issue(current);

        store.recordFailure(EMAIL, other, 5);

        assertThat(store.snapshot(EMAIL)).contains(current);
    }

    @Test
    @DisplayName("未知邮箱没有签发时刻")
    void unknownEmailHasNoIssueTime() {
        assertThat(store.lastIssuedAt("missing@example.com")).isEmpty();
    }
}
