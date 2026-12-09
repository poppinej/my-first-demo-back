package com.learn.app.repository;

import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import java.util.Optional;

/**
 * 投票的数据访问边界：只做 CRUD，不做"相同即取消、相反即切换"的判断。
 *
 * <p>切换语义属于业务层（{@code VoteService}），放进来就没法在不连数据库的单测里验证（design D1 的同类判断）。
 */
public interface PostVoteStore {

    /** 读某账号对某帖子的有效票；没有则空。 */
    Optional<PostVoteEntity> find(long postId, long userId);

    /** 插入一条新票；撞唯一键时抛 {@code DataIntegrityViolationException}，由业务层按"已存在"处理。 */
    void insert(PostVoteEntity vote);

    /** 把已有票改成另一个取值。 */
    void changeType(PostVoteEntity vote, VoteType type);

    /** 取消投票；返回是否真的删掉了一行。 */
    boolean delete(long postId, long userId);

    /** 某帖子某取值的有效票数。 */
    long count(long postId, VoteType type);
}
