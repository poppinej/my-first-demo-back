package com.learn.app.auth.store;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 进程内账号存储。
 *
 * <p>原子性由 {@link ConcurrentHashMap#compute} 提供：同一邮箱的「检查 + 写入」在一个桶锁内完成，
 * 因此并发注册只可能建出一个账号。数据随进程结束而消失，这是本期内存方案的已知限制。
 */
@Component
public class InMemoryUserStore implements UserStore {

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
