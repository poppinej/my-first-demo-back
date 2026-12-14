package com.learn.app.repository;

import com.learn.app.entity.UserEntity;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 操作者昵称的 MySQL 实现：一次 {@code findAllById} 批量取，避免列表逐条查账号。
 *
 * <p>只读 {@code users.nickname}；头像地址待 {@code add-user-profile} 落地 {@code users.avatar_url}
 * 后由这里补上，当前通知 条目的 {@code actorAvatar} 恒为 {@code null}（规格允许地址或 null，不允许空串）。
 */
@Repository
public class JpaActorProfileStore implements ActorProfileStore {

    private final UserJpaRepository users;

    public JpaActorProfileStore(UserJpaRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, String> nicknames(Collection<Long> actorIds) {
        if (actorIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> nicknames = new HashMap<>();
        for (UserEntity user : users.findAllById(actorIds)) {
            if (user.getNickname() != null && !user.getNickname().isBlank()) {
                nicknames.put(user.getId(), user.getNickname());
            }
        }
        return nicknames;
    }
}
