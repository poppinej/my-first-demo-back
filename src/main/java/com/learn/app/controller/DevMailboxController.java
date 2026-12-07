package com.learn.app.controller;

import com.learn.app.auth.mail.DevMailbox;
import com.learn.app.common.ApiResponse;
import io.swagger.v3.oas.annotations.Hidden;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * dev 专用发件箱读取端点。
 *
 * <p>只在 {@code dev} profile 注册；其他 profile 没有该 Bean，Spring 自然回 404/40400。前端不代理本端点， 开发者与自动化测试直接访问后端源。
 *
 * <p>对契约隐藏：开发期设施不属于对外接口。
 */
@Hidden
@RestController
@Profile("dev")
public class DevMailboxController {

    private final DevMailbox mailbox;

    public DevMailboxController(DevMailbox mailbox) {
        this.mailbox = mailbox;
    }

    @GetMapping("/api/dev/mailbox")
    public ApiResponse<List<DevMailbox.MailMessage>> list() {
        return ApiResponse.ok(mailbox.messages());
    }
}
