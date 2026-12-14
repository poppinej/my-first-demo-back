package com.learn.app.controller;

import com.learn.app.auth.security.AuthCookies;
import com.learn.app.common.ApiResponse;
import com.learn.app.dto.NotificationPageResponse;
import com.learn.app.dto.ReadAllResponse;
import com.learn.app.dto.UnreadCountResponse;
import com.learn.app.service.NotificationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 通知端点：列表、未读计数、单条标读、全部标读。
 *
 * <p>只做「绑定 + {@code @Valid} + 委派」。四个端点都是写语义的凭证：走 {@link ViewerResolver#writerId}，未登录 401、账号锁定
 * 423、账号不可用 403 全部由既有认证链产生；归属校验在 service 层完成，controller 不做判断。
 *
 * <p>每页上限是 50（不是帖子列表的 100）：通知条目带操作者展示字段，单页过大时批量取昵称的开销不划算。
 */
@RestController
@RequestMapping("/api/notifications")
@Validated
public class NotificationController {

    private final NotificationService notifications;
    private final ViewerResolver viewers;

    public NotificationController(NotificationService notifications, ViewerResolver viewers) {
        this.notifications = notifications;
        this.viewers = viewers;
    }

    @GetMapping
    public ApiResponse<NotificationPageResponse> list(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码从 1 开始") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "每页至少 1 条")
                    @Max(value = 50, message = "每页最多 50 条")
                    int size,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(notifications.list(viewers.writerId(accessToken), page, size));
    }

    @GetMapping("/unread-count")
    public ApiResponse<UnreadCountResponse> unreadCount(
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(notifications.unreadCount(viewers.writerId(accessToken)));
    }

    @PatchMapping("/{id}/read")
    public ApiResponse<UnreadCountResponse> markRead(
            @PathVariable long id,
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(notifications.markRead(id, viewers.writerId(accessToken)));
    }

    @PostMapping("/read-all")
    public ApiResponse<ReadAllResponse> markAllRead(
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken) {
        return ApiResponse.ok(notifications.markAllRead(viewers.writerId(accessToken)));
    }
}
