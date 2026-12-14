package com.learn.app.repository;

import java.util.Collection;
import java.util.Map;

/** 通知操作者的展示信息读取口：只取昵称，未登记的标识由 service 回退成「用户 + 后 6 位」。 */
public interface ActorProfileStore {

    /** 批量取昵称；查不到的标识不出现在返回值里。 */
    Map<Long, String> nicknames(Collection<Long> actorIds);
}
