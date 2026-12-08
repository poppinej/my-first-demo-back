package com.learn.app.support;

import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStore;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * service 层单测用的进程内账号存储替身。
 *
 * <p>生产装配只保留 {@code JpaUserStore}；本类把已删除的 {@code InMemoryUserStore} 语义原样搬到测试域， 让 {@code
 * AuthService*} 这类不碰数据库的单测继续用同步内存实现跑，不必为每个用例起 Spring 上下文。 原子性仍由 {@link ConcurrentHashMap#compute}
 * 提供。
 */
public class FakeUserStore implements UserStore {

    private final ConcurrentHashMap<String, AuthUser> byEmail = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AuthUser> byId = new ConcurrentHashMap<>();

    @Override
    public Optional<AuthUser> findByEmail(String normalizedEmail) {
        return Optional.ofNullable(byEmail.get(normalizedEmail));
    }

    @Override
    public Optional<AuthUser> findById(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<AuthUser> createIfAbsent(AuthUser candidate) {
        AuthUser[] created = new AuthUser[1];
        byEmail.compute(
                candidate.email(),
                (email, current) -> {
                    if (current != null) {
                        return current;
                    }
                    byId.put(candidate.id(), candidate);
                    created[0] = candidate;
                    return candidate;
                });
        return Optional.ofNullable(created[0]);
    }

    @Override
    public boolean replaceIf(AuthUser expected, AuthUser replacement) {
        boolean[] replaced = new boolean[1];
        byEmail.compute(
                replacement.email(),
                (email, current) -> {
                    if (current == null || !current.id().equals(expected.id())) {
                        return current;
                    }
                    byId.remove(current.id());
                    byId.put(replacement.id(), replacement);
                    replaced[0] = true;
                    return replacement;
                });
        return replaced[0];
    }

    @Override
    public void save(AuthUser user) {
        byEmail.compute(
                user.email(),
                (email, current) -> {
                    byId.put(user.id(), user);
                    return user;
                });
    }
}
