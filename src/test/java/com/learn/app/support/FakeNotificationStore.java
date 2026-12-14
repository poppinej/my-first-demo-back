package com.learn.app.support;

import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import com.learn.app.repository.NotificationPageResult;
import com.learn.app.repository.NotificationStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 测试用的进程内 {@link NotificationStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>它刻意复刻真库的三条性质：插入即未读、撤销是物理删行、已读时间只写一次。否则「未读口径只有一个来源」在单测里无从验证。
 */
public class FakeNotificationStore implements NotificationStore {

    private final Map<Long, NotificationEntity> notifications = new LinkedHashMap<>();
    private final AtomicLong idSequence = new AtomicLong();
    private final Clock clock;

    /** 置为 true 时，下一次 {@link #insert} 抛运行时异常，模拟通知写入失败。 */
    private boolean failOnNextInsert;

    public FakeNotificationStore(Clock clock) {
        this.clock = clock;
    }

    /** 让下一次插入失败：供「通知写入不拖垮主操作」的用例使用。 */
    public void failOnNextInsert() {
        this.failOnNextInsert = true;
    }

    public int size() {
        return notifications.size();
    }

    public List<NotificationEntity> all() {
        return new ArrayList<>(notifications.values());
    }

    /** 清空已写入的通知：让同一用例里的前置动作不干扰后续断言。 */
    public void clear() {
        notifications.clear();
    }

    @Override
    public void insert(NotificationEntity notification) {
        if (failOnNextInsert) {
            failOnNextInsert = false;
            throw new IllegalStateException("模拟通知写入失败");
        }
        Instant now = clock.instant();
        notification.setId(idSequence.incrementAndGet());
        notification.setCreatedAt(now);
        notification.setUpdatedAt(now);
        notification.setReadAt(null);
        notification.setDeletedAt(null);
        notification.setVersion(0);
        notifications.put(notification.getId(), notification);
    }

    @Override
    public boolean revoke(long recipientId, long actorId, NotificationType type, long postId) {
        return notifications
                .values()
                .removeIf(
                        notification ->
                                notification.getRecipientId() == recipientId
                                        && notification.getActorId() == actorId
                                        && notification.getType() == type
                                        && notification.getPostId() == postId);
    }

    @Override
    public NotificationPageResult findForRecipient(long recipientId, int page, int size) {
        List<NotificationEntity> mine =
                notifications.values().stream()
                        .filter(notification -> notification.getRecipientId() == recipientId)
                        .sorted(
                                Comparator.comparing(NotificationEntity::getCreatedAt)
                                        .thenComparing(NotificationEntity::getId)
                                        .reversed())
                        .toList();
        long offset = Math.max(0L, ((long) page - 1) * size);
        if (offset >= mine.size()) {
            return new NotificationPageResult(List.of(), mine.size());
        }
        int from = (int) offset;
        int to = (int) Math.min(offset + size, mine.size());
        return new NotificationPageResult(mine.subList(from, to), mine.size());
    }

    @Override
    public long countUnread(long recipientId) {
        return notifications.values().stream()
                .filter(notification -> notification.getRecipientId() == recipientId)
                .filter(notification -> notification.getReadAt() == null)
                .count();
    }

    @Override
    public Optional<NotificationEntity> find(long id, long recipientId) {
        return Optional.ofNullable(notifications.get(id))
                .filter(notification -> notification.getRecipientId() == recipientId);
    }

    @Override
    public boolean markRead(long id, long recipientId, Instant readAt) {
        NotificationEntity notification = notifications.get(id);
        if (notification == null
                || notification.getRecipientId() != recipientId
                || notification.getReadAt() != null) {
            return false;
        }
        notification.setReadAt(readAt);
        return true;
    }

    @Override
    public int markAllRead(long recipientId, Instant readAt) {
        int updated = 0;
        for (NotificationEntity notification : notifications.values()) {
            if (notification.getRecipientId() == recipientId && notification.getReadAt() == null) {
                notification.setReadAt(readAt);
                updated++;
            }
        }
        return updated;
    }
}
