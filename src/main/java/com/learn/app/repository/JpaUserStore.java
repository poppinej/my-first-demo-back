package com.learn.app.repository;

import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStore;
import com.learn.app.entity.UserEntity;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账号的 MySQL 实现：{@code UserStore} 的语义靠唯一约束与显式条件更新来保证。
 *
 * <p>并发注册靠 {@code uq_users_email} 唯一约束兜底：不做「先查后插」，冲突时把 {@link DataIntegrityViolationException}
 * 解释成「邮箱已存在」。事务用 {@link TransactionTemplate} 手写，冲突后可以干净回滚而不把外层 事务标记为 rollback-only。
 *
 * <p>{@code AuthUser} 与 {@link UserEntity} 的互转只发生在本类，service 层不感知实体。
 */
@Repository
public class JpaUserStore implements UserStore {

    private final UserJpaRepository users;
    private final TransactionTemplate transactions;

    public JpaUserStore(UserJpaRepository users, TransactionTemplate transactions) {
        this.users = users;
        this.transactions = transactions;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AuthUser> findByEmail(String normalizedEmail) {
        return users.findByEmail(normalizedEmail).map(JpaUserStore::toAuthUser);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AuthUser> findById(String id) {
        return parseId(id).flatMap(users::findById).map(JpaUserStore::toAuthUser);
    }

    @Override
    public Optional<AuthUser> createIfAbsent(AuthUser candidate) {
        try {
            return Optional.ofNullable(
                    transactions.execute(
                            status -> toAuthUser(users.saveAndFlush(toEntity(candidate)))));
        } catch (DataIntegrityViolationException duplicateEmail) {
            return Optional.empty();
        }
    }

    @Override
    @Transactional
    public boolean replaceIf(AuthUser expected, AuthUser replacement) {
        Optional<Long> expectedId = parseId(expected.id());
        if (expectedId.isEmpty()) {
            return false;
        }
        Optional<UserEntity> current = users.findByEmail(replacement.email());
        if (current.isEmpty() || !expectedId.get().equals(current.get().getId())) {
            return false;
        }
        apply(replacement, current.get());
        users.flush();
        return true;
    }

    @Override
    @Transactional
    public void save(AuthUser user) {
        Optional<UserEntity> existing = parseId(user.id()).flatMap(users::findById);
        if (existing.isEmpty()) {
            users.saveAndFlush(toEntity(user));
            return;
        }
        apply(user, existing.get());
        users.flush();
    }

    private static Optional<Long> parseId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(id));
        } catch (NumberFormatException notSnowflake) {
            return Optional.empty();
        }
    }

    private static UserEntity toEntity(AuthUser user) {
        UserEntity entity = new UserEntity();
        entity.setId(
                parseId(user.id())
                        .orElseThrow(
                                () -> new IllegalArgumentException("账号标识不是雪花数字：" + user.id())));
        entity.setEmail(user.email());
        entity.setPasswordHash(user.passwordHash());
        entity.setNickname(user.nickname());
        entity.setStatus(user.status());
        entity.setPasswordChangedAt(user.passwordChangedAt());
        entity.setDeletedAt(user.deletedAt());
        return entity;
    }

    private static void apply(AuthUser user, UserEntity entity) {
        entity.setEmail(user.email());
        entity.setPasswordHash(user.passwordHash());
        entity.setNickname(user.nickname());
        entity.setStatus(user.status());
        entity.setPasswordChangedAt(user.passwordChangedAt());
        entity.setDeletedAt(user.deletedAt());
    }

    private static AuthUser toAuthUser(UserEntity entity) {
        return new AuthUser(
                String.valueOf(entity.getId()),
                entity.getEmail(),
                entity.getPasswordHash(),
                entity.getNickname(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getPasswordChangedAt(),
                entity.getDeletedAt());
    }
}
