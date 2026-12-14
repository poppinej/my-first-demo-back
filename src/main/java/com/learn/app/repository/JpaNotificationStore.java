package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 通知的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>{@code id} 由 {@link SnowflakeIdGenerator} 生成（不用 {@code AUTO_INCREMENT}），{@code createdAt} /
 * {@code updatedAt} 由数据库默认值与 {@code ON UPDATE} 写入，实体侧只回读；{@code readAt} 是业务时间，由 service 传入。
 */
@Repository
public class JpaNotificationStore implements NotificationStore {

    private final NotificationJpaRepository notifications;
    private final SnowflakeIdGenerator idGenerator;

    public JpaNotificationStore(
            NotificationJpaRepository notifications, SnowflakeIdGenerator idGenerator) {
        this.notifications = notifications;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional
    public void insert(NotificationEntity notification) {
        notification.setId(idGenerator.nextId());
        notification.setDeletedAt(null);
        notification.setVersion(0);
        NotificationEntity saved = notifications.saveAndFlush(notification);
        // 主键已赋值让 Spring Data 走 merge：数据库生成的列只回读到托管副本，必须回填。
        notification.setCreatedAt(saved.getCreatedAt());
        notification.setUpdatedAt(saved.getUpdatedAt());
        notification.setVersion(saved.getVersion());
    }

    @Override
    @Transactional
    public boolean revoke(long recipientId, long actorId, NotificationType type, long postId) {
        return notifications.deleteBySource(recipientId, actorId, type, postId) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPageResult findForRecipient(long recipientId, int page, int size) {
        long total = notifications.countByRecipientIdAndDeletedAtIsNull(recipientId);
        long offset = Math.max(0L, ((long) page - 1) * size);
        if (total == 0 || offset >= total) {
            return new NotificationPageResult(List.of(), total);
        }
        return new NotificationPageResult(
                notifications.findPage(recipientId, PageRequest.of(page - 1, size)), total);
    }

    @Override
    @Transactional(readOnly = true)
    public long countUnread(long recipientId) {
        return notifications.countUnread(recipientId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<NotificationEntity> find(long id, long recipientId) {
        return notifications.findOwned(id, recipientId);
    }

    @Override
    @Transactional
    public boolean markRead(long id, long recipientId, Instant readAt) {
        return notifications.markRead(id, recipientId, readAt) == 1;
    }

    @Override
    @Transactional
    public int markAllRead(long recipientId, Instant readAt) {
        return notifications.markAllRead(recipientId, readAt);
    }
}
