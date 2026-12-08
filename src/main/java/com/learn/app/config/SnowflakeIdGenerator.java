package com.learn.app.config;

import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 雪花标识生成器：41 位毫秒时间戳 + 10 位 workerId + 12 位序列。
 *
 * <p>纪元固定为 2024-01-01T00:00:00Z；时间只从注入的 {@link Clock} 读取，便于测试构造回拨。
 *
 * <p>取值理由见 ADR-0004：主键必须应用生成且单调，随机主键会让 InnoDB 聚簇索引频繁页分裂。
 */
@Component
public class SnowflakeIdGenerator {

    /** 2024-01-01T00:00:00Z，41 位时间戳够用约 69 年。 */
    static final long EPOCH_MILLIS = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli();

    private static final int WORKER_ID_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    private static final long MAX_WORKER_ID = (1L << WORKER_ID_BITS) - 1;
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;

    /** 允许的时钟回拨上限；超过即视为时钟不可信。 */
    private static final long MAX_ROLLBACK_MILLIS = 5;

    private final Clock clock;
    private final long workerId;

    private long lastMillis = -1;
    private long sequence;

    public SnowflakeIdGenerator(Clock clock, @Value("${app.id.worker-id:0}") long workerId) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException(
                    "workerId 必须在 0.." + MAX_WORKER_ID + " 之间，当前为 " + workerId);
        }
        this.clock = clock;
        this.workerId = workerId;
    }

    public synchronized long nextId() {
        long now = clock.millis();

        if (now < EPOCH_MILLIS) {
            throw new IllegalStateException(
                    "当前时间 "
                            + Instant.ofEpochMilli(now)
                            + " 早于纪元 "
                            + Instant.ofEpochMilli(EPOCH_MILLIS)
                            + "，拒绝生成标识");
        }

        if (now < lastMillis) {
            long rollback = lastMillis - now;
            if (rollback > MAX_ROLLBACK_MILLIS) {
                throw new IllegalStateException(
                        "检测到时钟回拨 " + rollback + "ms，超出 " + MAX_ROLLBACK_MILLIS + "ms 容忍范围，拒绝生成标识");
            }
            while (now < lastMillis) {
                Thread.onSpinWait();
                now = clock.millis();
            }
        }

        if (now == lastMillis) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {
                now = waitNextMillis(lastMillis);
            }
        } else {
            sequence = 0;
        }

        lastMillis = now;
        return ((now - EPOCH_MILLIS) << (WORKER_ID_BITS + SEQUENCE_BITS))
                | (workerId << SEQUENCE_BITS)
                | sequence;
    }

    private long waitNextMillis(long boundary) {
        long now = clock.millis();
        while (now <= boundary) {
            Thread.onSpinWait();
            now = clock.millis();
        }
        return now;
    }
}
