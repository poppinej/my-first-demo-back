package com.learn.app.auth.store;

import java.time.Instant;
import java.util.Optional;

/** refresh token 存储；只存哈希，原文只出现在 cookie 与响应头里。 */
public interface RefreshTokenStore {

    void store(RefreshTokenRecord record);

    Optional<RefreshTokenRecord> findByHash(String tokenHash);

    /**
     * 原子轮换：在同一临界区内作废当前令牌、写入后继记录，并返回后继记录。
     *
     * <p>「作废旧 → 写新」必须在同一个临界区里完成，否则重放请求可能在两步之间撤销整链， 而后续写入的后继仍然有效。
     *
     * <p>三种结果：当前令牌可轮换时返回后继；已作废（重放）时撤销整条轮换链并返回空；已过期时只返回空、 不撤销整链。并发轮换同一令牌只有一次成功。
     */
    Optional<RefreshTokenRecord> rotate(
            String currentHash, RefreshTokenRecord successor, Instant now);

    /** 撤销同族全部令牌，用于重放检测后的整链失效。 */
    void revokeFamily(String familyId, Instant now);
}
