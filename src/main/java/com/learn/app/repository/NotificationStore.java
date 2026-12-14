package com.learn.app.repository;

import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import java.time.Instant;
import java.util.Optional;

/**
 * 通知的数据访问口径。
 *
 * <p>所有读取都带接收人条件：归口校验在 store 层完成，service 不需要先查再判归属，也就不会出现「查到但忘了判断」的路径。
 *
 * <p>撤销（{@link #revoke}）是物理删行：关系不存在时通知不应继续存在（design 2.1 的删除策略）。
 */
public interface NotificationStore {

    /** 写入一条未读通知；标识与审计时间由实现生成。 */
    void insert(NotificationEntity notification);

    /** 物理删除同一来源的通知，返回是否确有行被删除。 */
    boolean revoke(long recipientId, long actorId, NotificationType type, long postId);

    /** 接收人的通知分页，按创建时间倒序。 */
    NotificationPageResult findForRecipient(long recipientId, int page, int size);

    /** 接收人的未读条数。 */
    long countUnread(long recipientId);

    /** 按接收人取单条；他人的通知与不存在同形（{@code empty}）。 */
    Optional<NotificationEntity> find(long id, long recipientId);

    /** 未读时写入 {@code readAt}，已读行不改写；返回是否确有行被更新。 */
    boolean markRead(long id, long recipientId, Instant readAt);

    /** 把接收人的全部未读标为已读，返回受影响行数。 */
    int markAllRead(long recipientId, Instant readAt);
}
