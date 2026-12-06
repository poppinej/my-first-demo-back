package com.learn.app.auth.store;

import java.util.Optional;

/**
 * 账号存储。
 *
 * <p>只暴露领域操作，不暴露底层容器；换 MySQL 时替换实现，服务层不动。 所有写操作都必须保证同一邮箱的原子性，否则并发注册会建出两个账号。
 */
public interface UserStore {

    Optional<AuthUser> findByEmail(String normalizedEmail);

    Optional<AuthUser> findById(String id);

    /** 原子插入：邮箱已存在时返回 {@code empty}，由调用方决定如何响应。 */
    Optional<AuthUser> createIfAbsent(AuthUser candidate);

    /**
     * 原子替换：仅当当前槽位的 {@code id} 与 {@code expected.id()} 一致时才写入。
     *
     * <p>用于「宽限期已过的未验证账号被软删除并重建」这一场景，避免覆盖并发注册的结果。
     */
    boolean replaceIf(AuthUser expected, AuthUser replacement);

    /** 按 {@code id} 覆盖写入，仅用于状态迁移。 */
    void save(AuthUser user);
}
