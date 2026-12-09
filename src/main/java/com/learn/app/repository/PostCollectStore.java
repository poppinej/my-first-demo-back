package com.learn.app.repository;

import com.learn.app.entity.PostCollectEntity;
import java.util.Optional;

/**
 * 收藏的数据访问边界：只做 CRUD 与「我的收藏」查询，不做"再次提交即取消"的判断。
 *
 * <p>切换语义属于业务层（{@code CollectService}），放进来就没法在不连数据库的单测里验证（与 {@link PostVoteStore} 同一判据）。
 */
public interface PostCollectStore {

    /** 读某账号对某帖子的有效收藏；没有则空。 */
    Optional<PostCollectEntity> find(long postId, long userId);

    /** 插入一条新收藏；撞唯一键时抛 {@code DataIntegrityViolationException}，由业务层按"已存在"处理。 */
    void insert(PostCollectEntity collect);

    /** 取消收藏；返回是否真的删掉了一行。 */
    boolean delete(long postId, long userId);

    /** 某帖子的有效收藏数。 */
    long count(long postId);

    /**
     * 某账号的收藏分页，按收藏时间倒序。
     *
     * <p>只含仍可见的已发布帖子：已软删除的帖子与撤回为草稿的帖子都不出现，也不计入 {@code total}（design D12）。
     */
    PostPageResult findMine(long userId, int page, int size);
}
