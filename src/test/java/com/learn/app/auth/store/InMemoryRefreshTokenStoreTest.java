package com.learn.app.auth.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：轮换后旧令牌立即失效，重放撤销整链，存储只认哈希键。 */
class InMemoryRefreshTokenStoreTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final Instant FAR_FUTURE = START.plus(Duration.ofDays(7));

    private final InMemoryRefreshTokenStore store = new InMemoryRefreshTokenStore();

    private static RefreshTokenRecord token(String hash, String family, Instant expiresAt) {
        return new RefreshTokenRecord(hash, "user-1", family, START, expiresAt, null, null);
    }

    private static RefreshTokenRecord successor(String hash, String family) {
        return token(hash, family, FAR_FUTURE);
    }

    @Test
    @DisplayName("只按哈希键检索，用令牌原文查不到")
    void lookupUsesHashKeyOnly() {
        store.store(token("sha-256-of-raw", "family-1", FAR_FUTURE));

        assertThat(store.findByHash("sha-256-of-raw")).isPresent();
        assertThat(store.findByHash("raw-refresh-token")).isEmpty();
    }

    @Test
    @DisplayName("轮换后旧令牌立即不可再用，并指向新令牌")
    void rotationConsumesOldToken() {
        store.store(token("old", "family-1", FAR_FUTURE));

        assertThat(store.rotate("old", successor("next", "family-1"), START))
                .hasValueSatisfying(record -> assertThat(record.tokenHash()).isEqualTo("next"));

        assertThat(store.findByHash("old"))
                .hasValueSatisfying(
                        record -> {
                            assertThat(record.revokedAt()).isEqualTo(START);
                            assertThat(record.replacedBy()).isEqualTo("next");
                            assertThat(record.usableAt(START)).isFalse();
                        });
        assertThat(store.findByHash("next")).isPresent();
    }

    @Test
    @DisplayName("重放已作废令牌会撤销整链，包括当前有效的那枚")
    void replayRevokesWholeChain() {
        store.store(token("v1", "family-1", FAR_FUTURE));
        store.rotate("v1", successor("v2", "family-1"), START);

        assertThat(store.rotate("v1", successor("v3", "family-1"), START)).isEmpty();

        assertThat(store.findByHash("v2"))
                .hasValueSatisfying(record -> assertThat(record.usableAt(START)).isFalse());
        assertThat(store.findByHash("v3")).isEmpty();
    }

    @Test
    @DisplayName("过期令牌不可轮换，且不触发整链撤销")
    void expiredTokenCannotRotate() {
        store.store(token("stale", "family-1", START.minusSeconds(1)));
        store.store(token("alive", "family-1", FAR_FUTURE));

        assertThat(store.rotate("stale", successor("next", "family-1"), START)).isEmpty();

        assertThat(store.findByHash("next")).isEmpty();
        assertThat(store.findByHash("alive"))
                .hasValueSatisfying(record -> assertThat(record.usableAt(START)).isTrue());
    }

    @Test
    @DisplayName("并发轮换同一令牌只有一次成功，且撤销后不留有效后继")
    void concurrentRotationKeepsNoUsableSuccessor() throws Exception {
        store.store(token("old", "family-1", FAR_FUTURE));

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Optional<RefreshTokenRecord>>> futures = new ArrayList<>();
        for (int index = 0; index < threads; index++) {
            String hash = "next-" + index;
            futures.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return store.rotate("old", successor(hash, "family-1"), START);
                            }));
        }
        start.countDown();

        int winners = 0;
        for (Future<Optional<RefreshTokenRecord>> future : futures) {
            if (future.get(5, TimeUnit.SECONDS).isPresent()) {
                winners++;
            }
        }
        pool.shutdown();

        assertThat(winners).isEqualTo(1);
        assertThat(store.findByHash("old"))
                .hasValueSatisfying(record -> assertThat(record.usableAt(START)).isFalse());
        for (int index = 0; index < threads; index++) {
            if (store.findByHash("next-" + index).isPresent()) {
                assertThat(store.findByHash("next-" + index).orElseThrow().usableAt(START))
                        .isFalse();
            }
        }
    }

    @Test
    @DisplayName("整族撤销只影响同族，且不覆盖已有撤销时刻")
    void revokeFamilyTouchesOnlyThatFamily() {
        store.store(token("a", "family-1", FAR_FUTURE));
        store.store(token("b", "family-1", FAR_FUTURE));
        store.store(token("c", "family-2", FAR_FUTURE));

        Instant earlier = START.minus(Duration.ofMinutes(5));
        store.rotate("b", successor("next", "family-1"), earlier);

        store.revokeFamily("family-1", START);

        assertThat(store.findByHash("a"))
                .hasValueSatisfying(record -> assertThat(record.usableAt(START)).isFalse());
        assertThat(store.findByHash("b"))
                .hasValueSatisfying(record -> assertThat(record.revokedAt()).isEqualTo(earlier));
        assertThat(store.findByHash("c"))
                .hasValueSatisfying(record -> assertThat(record.usableAt(START)).isTrue());
    }
}
