package com.learn.app.auth.store;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * 进程内 refresh token 存储；键是令牌原文的 SHA-256 十六进制，原文永不出现在这里。
 *
 * <p>所有写操作共用一把锁：轮换要「读旧 → 作废旧 → 写新 → 可能撤销整链」，拆成多次原子操作就 会出现「撤销发生在写入之前、后继却仍然有效」的窗口。
 */
@Component
public class InMemoryRefreshTokenStore implements RefreshTokenStore {

    private final ConcurrentHashMap<String, RefreshTokenRecord> tokens = new ConcurrentHashMap<>();
    private final Lock lock = new ReentrantLock();

    @Override
    public void store(RefreshTokenRecord record) {
        lock.lock();
        try {
            tokens.put(record.tokenHash(), record);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<RefreshTokenRecord> findByHash(String tokenHash) {
        return Optional.ofNullable(tokens.get(tokenHash));
    }

    @Override
    public Optional<RefreshTokenRecord> rotate(
            String currentHash, RefreshTokenRecord successor, Instant now) {
        lock.lock();
        try {
            RefreshTokenRecord current = tokens.get(currentHash);
            if (current == null) {
                return Optional.empty();
            }
            if (current.revokedAt() != null) {
                // 重放：整链撤销后再返回空，调用方得到与其他失败同形的 401。
                revokeFamilyLocked(current.familyId(), now);
                return Optional.empty();
            }
            if (!current.usableAt(now)) {
                return Optional.empty();
            }
            tokens.put(currentHash, current.replaced(now, successor.tokenHash()));
            tokens.put(successor.tokenHash(), successor);
            return Optional.of(successor);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void revokeFamily(String familyId, Instant now) {
        lock.lock();
        try {
            revokeFamilyLocked(familyId, now);
        } finally {
            lock.unlock();
        }
    }

    private void revokeFamilyLocked(String familyId, Instant now) {
        tokens.replaceAll(
                (hash, record) ->
                        familyId.equals(record.familyId()) && record.revokedAt() == null
                                ? record.revoked(now)
                                : record);
    }
}
