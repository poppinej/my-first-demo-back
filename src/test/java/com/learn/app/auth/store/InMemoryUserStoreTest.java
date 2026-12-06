package com.learn.app.auth.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：同一邮箱最多一个账号，替换必须基于预期版本。 */
class InMemoryUserStoreTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-04T00:00:00Z");

    private final InMemoryUserStore store = new InMemoryUserStore();

    private static AuthUser user(String id, String email, UserStatus status) {
        return new AuthUser(id, email, "$2a$10$hash", null, status, CREATED_AT, CREATED_AT, null);
    }

    @Test
    @DisplayName("同一邮箱只能创建一次，第二次返回空")
    void createIfAbsentRejectsDuplicateEmail() {
        assertThat(store.createIfAbsent(user("1", "a@example.com", UserStatus.EMAIL_UNVERIFIED)))
                .isPresent();
        assertThat(store.createIfAbsent(user("2", "a@example.com", UserStatus.EMAIL_UNVERIFIED)))
                .isEmpty();

        assertThat(store.findByEmail("a@example.com"))
                .get()
                .extracting(AuthUser::id)
                .isEqualTo("1");
    }

    @Test
    @DisplayName("并发创建同一邮箱只有一个成功")
    void concurrentCreateKeepsSingleAccount() throws Exception {
        int threads = 8;
        List<AuthUser> candidates =
                IntStream.range(0, threads)
                        .mapToObj(
                                index ->
                                        user(
                                                "id-" + index,
                                                "race@example.com",
                                                UserStatus.EMAIL_UNVERIFIED))
                        .toList();

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        try {
            for (AuthUser candidate : candidates) {
                pool.submit(
                        () -> {
                            start.await();
                            if (store.createIfAbsent(candidate).isPresent()) {
                                successes.incrementAndGet();
                            }
                            return null;
                        });
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(store.findByEmail("race@example.com")).isPresent();
    }

    @Test
    @DisplayName("按传入键精确匹配，规范化由上层的服务负责")
    void lookupIsExactKeyMatch() {
        store.createIfAbsent(user("1", "a@example.com", UserStatus.EMAIL_UNVERIFIED));

        assertThat(store.findByEmail("A@Example.com")).isEmpty();
    }

    @Test
    @DisplayName("替换仅在预期账号一致时生效")
    void replaceIfRequiresMatchingId() {
        store.createIfAbsent(user("1", "a@example.com", UserStatus.EMAIL_UNVERIFIED));

        assertThat(
                        store.replaceIf(
                                user("999", "a@example.com", UserStatus.EMAIL_UNVERIFIED),
                                user("2", "a@example.com", UserStatus.EMAIL_UNVERIFIED)))
                .isFalse();
        assertThat(store.findByEmail("a@example.com"))
                .get()
                .extracting(AuthUser::id)
                .isEqualTo("1");

        assertThat(
                        store.replaceIf(
                                user("1", "a@example.com", UserStatus.EMAIL_UNVERIFIED),
                                user("2", "a@example.com", UserStatus.EMAIL_UNVERIFIED)))
                .isTrue();
        assertThat(store.findByEmail("a@example.com"))
                .get()
                .extracting(AuthUser::id)
                .isEqualTo("2");
        assertThat(store.findById("1")).isEmpty();
    }

    @Test
    @DisplayName("状态迁移后按 id 也能查到新状态")
    void saveUpdatesStatus() {
        store.createIfAbsent(user("1", "a@example.com", UserStatus.EMAIL_UNVERIFIED));
        Optional<AuthUser> current = store.findByEmail("a@example.com");

        assertThat(current).isPresent();
        store.save(current.orElseThrow().withStatus(UserStatus.ACTIVE, CREATED_AT));

        assertThat(store.findById("1"))
                .get()
                .extracting(AuthUser::status)
                .isEqualTo(UserStatus.ACTIVE);
    }
}
