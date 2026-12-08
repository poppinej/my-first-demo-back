package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** 验收 data-layer：账号落库后的唯一性、原子替换与软删除可见性。 */
@SpringBootTest
class JpaUserStoreTest {

    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired private JpaUserStore store;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void cleanUsers() {
        jdbc.update("DELETE FROM users");
    }

    @Test
    @DisplayName("并发创建同一邮箱只落一行，其余返回 empty")
    void concurrentCreateKeepsSingleAccount() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Optional<AuthUser>>> jobs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            long candidateId = 900_000L + i;
            jobs.add(
                    () -> {
                        start.await();
                        return store.createIfAbsent(
                                user(candidateId, "race@example.com", UserStatus.ACTIVE));
                    });
        }

        List<Future<Optional<AuthUser>>> futures = new ArrayList<>();
        for (Callable<Optional<AuthUser>> job : jobs) {
            futures.add(pool.submit(job));
        }
        start.countDown();

        long created = 0;
        for (Future<Optional<AuthUser>> future : futures) {
            if (future.get(30, TimeUnit.SECONDS).isPresent()) {
                created++;
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        Long rows =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM users WHERE email = ?",
                        Long.class,
                        "race@example.com");
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    @DisplayName("同一邮箱重复创建返回 empty，原账号不变")
    void duplicateCreateReturnsEmpty() {
        AuthUser first =
                store.createIfAbsent(user(1L, "dup@example.com", UserStatus.ACTIVE)).orElseThrow();

        Optional<AuthUser> second =
                store.createIfAbsent(user(2L, "dup@example.com", UserStatus.ACTIVE));

        assertThat(second).isEmpty();
        assertThat(store.findByEmail("dup@example.com").orElseThrow().id()).isEqualTo(first.id());
    }

    @Test
    @DisplayName("replaceIf 仅在 id 与槽位一致时替换，版本随之递增")
    void replaceIfRequiresMatchingId() {
        AuthUser current =
                store.createIfAbsent(user(11L, "slot@example.com", UserStatus.EMAIL_UNVERIFIED))
                        .orElseThrow();
        AuthUser wrongSlot = user(12L, "slot@example.com", UserStatus.DELETED);

        assertThat(store.replaceIf(wrongSlot, user(13L, "slot@example.com", UserStatus.ACTIVE)))
                .isFalse();
        assertThat(store.findByEmail("slot@example.com").orElseThrow().id())
                .isEqualTo(current.id());

        AuthUser replacement = user(11L, "slot@example.com", UserStatus.ACTIVE);
        assertThat(store.replaceIf(current, replacement)).isTrue();

        AuthUser reloaded = store.findByEmail("slot@example.com").orElseThrow();
        assertThat(reloaded.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(versionOf(11L)).isEqualTo(1);
    }

    @Test
    @DisplayName("save 覆盖状态后版本递增，已删除账号仍可按邮箱读到")
    void saveOverwritesAndDeletedAccountStaysReadable() {
        AuthUser created =
                store.createIfAbsent(user(21L, "gone@example.com", UserStatus.ACTIVE))
                        .orElseThrow();
        assertThat(versionOf(21L)).isZero();

        AuthUser deleted =
                new AuthUser(
                        created.id(),
                        created.email(),
                        created.passwordHash(),
                        created.nickname(),
                        UserStatus.DELETED,
                        created.createdAt(),
                        created.passwordChangedAt(),
                        Instant.parse("2026-02-01T00:00:00Z"));
        store.save(deleted);

        assertThat(versionOf(21L)).isEqualTo(1);
        AuthUser reloaded = store.findByEmail("gone@example.com").orElseThrow();
        assertThat(reloaded.status()).isEqualTo(UserStatus.DELETED);
        assertThat(reloaded.deletedAt()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
        assertThat(store.findById(created.id())).isPresent();
    }

    @Test
    @DisplayName("非数字 id 按不存在处理，不抛异常")
    void findByIdIgnoresNonNumericId() {
        assertThat(store.findById("not-a-number")).isEmpty();
    }

    private int versionOf(long id) {
        Integer version =
                jdbc.queryForObject("SELECT version FROM users WHERE id = ?", Integer.class, id);
        return version == null ? -1 : version;
    }

    private static AuthUser user(long id, String email, UserStatus status) {
        return new AuthUser(
                String.valueOf(id),
                email,
                "$2a$10$0123456789012345678901234567890123456789012345678901",
                "nickname-" + id,
                status,
                CREATED_AT,
                null,
                status == UserStatus.DELETED ? Instant.parse("2026-02-01T00:00:00Z") : null);
    }
}
