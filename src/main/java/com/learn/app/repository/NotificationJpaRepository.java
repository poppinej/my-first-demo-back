package com.learn.app.repository;

import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 通知表的 Spring Data 入口，只由 {@link JpaNotificationStore} 使用。
 *
 * <p>统一带 {@code deletedAt IS NULL}：撤销即删行，这一列本应恒为 {@code null}，但业务读取仍按约定显式过滤。
 */
public interface NotificationJpaRepository extends JpaRepository<NotificationEntity, Long> {

    @Query(
            "SELECT n FROM NotificationEntity n"
                    + " WHERE n.recipientId = :recipientId AND n.deletedAt IS NULL"
                    + " ORDER BY n.createdAt DESC, n.id DESC")
    java.util.List<NotificationEntity> findPage(
            @Param("recipientId") long recipientId, Pageable pageable);

    long countByRecipientIdAndDeletedAtIsNull(long recipientId);

    @Query(
            "SELECT COUNT(n) FROM NotificationEntity n"
                    + " WHERE n.recipientId = :recipientId"
                    + " AND n.deletedAt IS NULL AND n.readAt IS NULL")
    long countUnread(@Param("recipientId") long recipientId);

    @Query(
            "SELECT n FROM NotificationEntity n"
                    + " WHERE n.id = :id AND n.recipientId = :recipientId"
                    + " AND n.deletedAt IS NULL")
    Optional<NotificationEntity> findOwned(
            @Param("id") long id, @Param("recipientId") long recipientId);

    /** 单条标读：只改未读行，已读行的 {@code read_at} 不被改写；批量更新绕过 JPA 时同步自增乐观锁版本。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "UPDATE NotificationEntity n SET n.readAt = :readAt, n.version = n.version + 1"
                    + " WHERE n.id = :id AND n.recipientId = :recipientId"
                    + " AND n.deletedAt IS NULL AND n.readAt IS NULL")
    int markRead(
            @Param("id") long id,
            @Param("recipientId") long recipientId,
            @Param("readAt") Instant readAt);

    /** 全部标读：单条 UPDATE，返回受影响行数即本次改变状态的条数；同步自增乐观锁版本。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "UPDATE NotificationEntity n SET n.readAt = :readAt, n.version = n.version + 1"
                    + " WHERE n.recipientId = :recipientId"
                    + " AND n.deletedAt IS NULL AND n.readAt IS NULL")
    int markAllRead(@Param("recipientId") long recipientId, @Param("readAt") Instant readAt);

    /** 撤销：物理删除同一来源的行。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "DELETE FROM NotificationEntity n"
                    + " WHERE n.recipientId = :recipientId AND n.actorId = :actorId"
                    + " AND n.type = :type AND n.postId = :postId")
    int deleteBySource(
            @Param("recipientId") long recipientId,
            @Param("actorId") long actorId,
            @Param("type") NotificationType type,
            @Param("postId") long postId);
}
