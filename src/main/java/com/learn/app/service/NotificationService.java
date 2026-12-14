package com.learn.app.service;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.NotificationPageResponse;
import com.learn.app.dto.NotificationResponse;
import com.learn.app.dto.ReadAllResponse;
import com.learn.app.dto.UnreadCountResponse;
import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import com.learn.app.repository.ActorProfileStore;
import com.learn.app.repository.NotificationPageResult;
import com.learn.app.repository.NotificationStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 通知的单一读写入口：四类事件都从这里落库，撤销、列表与标读也只有这一个出口。
 *
 * <p>两个写入方法都用 {@code REQUIRES_NEW}：主操作（点赞、收藏、评论）本身不建事务，通知写入必须是独立事务；即使将来主操作被包进 事务，通知也应能独立回滚。调用方用
 * try/catch 包住并只记 WARN，通知失败不拖垮主操作（design 3.2）。
 *
 * <p>{@code recipientId == actorId} 时直接返回：自己的动作不通知自己。
 */
@Service
public class NotificationService {

    /** 契约要求时间以 {@code Z} 结尾并保留三位毫秒，与帖子、评论响应一致。 */
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private static final int DISPLAY_NAME_TAIL = 6;

    private final NotificationStore notifications;
    private final ActorProfileStore profiles;
    private final Clock clock;

    public NotificationService(
            NotificationStore notifications, ActorProfileStore profiles, Clock clock) {
        this.notifications = notifications;
        this.profiles = profiles;
        this.clock = clock;
    }

    /** 记录一条未读通知；接收人就是操作者时不插入。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            NotificationType type,
            long recipientId,
            long actorId,
            long postId,
            String postTitle,
            Long commentId) {
        if (recipientId == actorId) {
            return;
        }
        NotificationEntity notification = new NotificationEntity();
        notification.setRecipientId(recipientId);
        notification.setActorId(actorId);
        notification.setType(type);
        notification.setPostId(postId);
        notification.setPostTitle(postTitle);
        notification.setCommentId(commentId);
        notification.setReadAt(null);
        notifications.insert(notification);
    }

    /** 撤销同一来源的通知（物理删行）：取消点赞 / 取消收藏时调用。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revoke(long recipientId, long actorId, NotificationType type, long postId) {
        notifications.revoke(recipientId, actorId, type, postId);
    }

    /** 时间倒序分页；展示名一次批量取昵称，不逐条查账号。目标帖子失效不影响列表。 */
    @Transactional(readOnly = true)
    public NotificationPageResponse list(long recipientId, int page, int size) {
        NotificationPageResult result = notifications.findForRecipient(recipientId, page, size);
        Map<Long, String> nicknames =
                profiles.nicknames(
                        result.items().stream()
                                .map(NotificationEntity::getActorId)
                                .distinct()
                                .toList());
        List<NotificationResponse> items =
                result.items().stream().map(entity -> toResponse(entity, nicknames)).toList();
        return new NotificationPageResponse(items, page, size, result.total());
    }

    /** 未读计数：与列表中 {@code read=false} 的条数同源，都来自 {@code read_at IS NULL}。 */
    @Transactional(readOnly = true)
    public UnreadCountResponse unreadCount(long recipientId) {
        return new UnreadCountResponse(notifications.countUnread(recipientId));
    }

    /**
     * 单条标读：不存在与不属于调用方同形 404，不用 403 暴露他人通知的存在性。
     *
     * <p>重复调用仍返回 200：已读条目的 {@code read_at} 由 store 的 {@code IS NULL} 条件保护，不会被改写。
     */
    @Transactional
    public UnreadCountResponse markRead(long id, long recipientId) {
        notifications
                .find(id, recipientId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        notifications.markRead(id, recipientId, clock.instant());
        return unreadCount(recipientId);
    }

    /** 全部标读：{@code updatedCount} 是本次真正改变状态的条数，重复调用为 0。 */
    @Transactional
    public ReadAllResponse markAllRead(long recipientId) {
        return new ReadAllResponse(notifications.markAllRead(recipientId, clock.instant()));
    }

    private NotificationResponse toResponse(
            NotificationEntity entity, Map<Long, String> nicknames) {
        return new NotificationResponse(
                String.valueOf(entity.getId()),
                entity.getType().code(),
                entity.getReadAt() != null,
                format(entity.getReadAt()),
                format(entity.getCreatedAt()),
                String.valueOf(entity.getActorId()),
                displayName(entity.getActorId(), nicknames.get(entity.getActorId())),
                // 头像待 add-user-profile 落地 users.avatar_url；规格允许 null，不允许空串。
                null,
                String.valueOf(entity.getPostId()),
                entity.getPostTitle(),
                entity.getCommentId() == null ? null : String.valueOf(entity.getCommentId()));
    }

    /** 展示名：优先昵称，未设置时回退为「用户」加标识后 6 位；接入 common/DisplayName 后改为委派。 */
    private static String displayName(long actorId, String nickname) {
        if (nickname != null && !nickname.isBlank()) {
            return nickname;
        }
        String digits = String.valueOf(actorId);
        String tail =
                digits.length() <= DISPLAY_NAME_TAIL
                        ? digits
                        : digits.substring(digits.length() - DISPLAY_NAME_TAIL);
        return "用户" + tail;
    }

    private static String format(Instant instant) {
        return instant == null ? null : TIMESTAMP.format(instant);
    }
}
