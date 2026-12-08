package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 data-layer：标识由应用生成、重启后不复用，因此生成器本身要可并发且单调。 */
class SnowflakeIdGeneratorTest {

    @Test
    @DisplayName("并发生成 1 万个标识互不相同")
    void concurrentIdsAreUnique() throws Exception {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(Clock.systemUTC(), 1);
        int threads = 8;
        int perThread = 1250;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<List<Long>>> jobs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            jobs.add(
                    () -> {
                        start.await();
                        List<Long> ids = new ArrayList<>(perThread);
                        for (int i = 0; i < perThread; i++) {
                            ids.add(generator.nextId());
                        }
                        return ids;
                    });
        }

        List<Future<List<Long>>> futures = new ArrayList<>();
        for (Callable<List<Long>> job : jobs) {
            futures.add(pool.submit(job));
        }
        start.countDown();

        Set<Long> ids = new HashSet<>();
        for (Future<List<Long>> future : futures) {
            ids.addAll(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(ids).hasSize(threads * perThread);
        assertThat(ids).allMatch(id -> id > 0);
    }

    @Test
    @DisplayName("相邻调用严格递增")
    void idsIncreaseMonotonically() {
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(Clock.systemUTC(), 2);

        long previous = generator.nextId();
        for (int i = 0; i < 2000; i++) {
            long current = generator.nextId();
            assertThat(current).isGreaterThan(previous);
            previous = current;
        }
    }

    @Test
    @DisplayName("时钟回拨超过阈值时抛受控错误，不返回重复标识")
    void clockRollbackBeyondToleranceFailsFast() {
        MutableClock clock = new MutableClock(1_750_000_000_000L);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock, 3);
        generator.nextId();

        clock.shift(-20);

        assertThatThrownBy(generator::nextId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("回拨");
    }

    @Test
    @DisplayName("时钟回拨在阈值内自旋等待后恢复生成")
    void clockRollbackWithinToleranceRecovers() throws Exception {
        MutableClock clock = new MutableClock(1_750_000_000_000L);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock, 4);
        generator.nextId();

        clock.shift(-3);
        Thread advancing =
                new Thread(
                        () -> {
                            sleep(50);
                            clock.shift(10);
                        });
        advancing.start();

        long id = generator.nextId();
        advancing.join();

        assertThat(id).isPositive();
    }

    @Test
    @DisplayName("workerId 超出 10 位范围时拒绝构造")
    void rejectsWorkerIdOutOfRange() {
        assertThatThrownBy(() -> new SnowflakeIdGenerator(Clock.systemUTC(), 1024))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SnowflakeIdGenerator(Clock.systemUTC(), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("当前时间早于纪元时拒绝生成，避免产生负主键")
    void rejectsTimeBeforeEpoch() {
        MutableClock clock = new MutableClock(1_600_000_000_000L);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock, 5);

        assertThatThrownBy(generator::nextId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("纪元");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 可手动推进的时钟，用于构造回拨场景。 */
    private static final class MutableClock extends Clock {

        private volatile long millis;

        private MutableClock(long millis) {
            this.millis = millis;
        }

        private void shift(long delta) {
            this.millis += delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }
}
