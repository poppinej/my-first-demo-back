package com.learn.app.support;

import com.learn.app.repository.ActorProfileStore;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** 测试用的进程内 {@link ActorProfileStore}：只登记昵称，未登记的标识由 service 回退成「用户 + 后 6 位」。 */
public class FakeActorProfileStore implements ActorProfileStore {

    private final Map<Long, String> nicknames = new HashMap<>();

    /** 登记一个账号的昵称。 */
    public FakeActorProfileStore withNickname(long actorId, String nickname) {
        nicknames.put(actorId, nickname);
        return this;
    }

    @Override
    public Map<Long, String> nicknames(Collection<Long> actorIds) {
        Map<Long, String> found = new HashMap<>();
        for (Long actorId : actorIds) {
            String nickname = nicknames.get(actorId);
            if (nickname != null) {
                found.put(actorId, nickname);
            }
        }
        return found;
    }
}
