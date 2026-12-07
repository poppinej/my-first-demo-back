package com.learn.app.controller;

import com.learn.app.auth.dto.VerificationConfirmRequest;
import com.learn.app.auth.dto.VerificationResendRequest;
import com.learn.app.auth.verification.VerificationService;
import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * 邮箱验证端点。
 *
 * <p>只接受 POST + JSON，且不下发任何 cookie：验证成功不等于登录，会话只能由登录端点签发。415/400/405 由全局 异常出口统一成形。
 */
@RestController
@RequestMapping("/api/auth/verify")
public class VerificationController {

    private final VerificationService verificationService;

    public VerificationController(VerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @PostMapping(value = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<Void> confirm(@Valid @RequestBody VerificationConfirmRequest request) {
        verificationService.confirm(request.email(), request.code());
        return ApiResponse.ok(null);
    }

    @PostMapping(value = "/resend", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<Void> resend(@Valid @RequestBody VerificationResendRequest request) {
        verificationService.resend(request.email());
        return ApiResponse.ok(null);
    }

    /**
     * 非 POST 一律 405/40500。
     *
     * <p>不依赖框架默认行为：Spring 对未显式映射的 OPTIONS 会自己回 200 并带 Allow 头，绕过统一错误体。
     */
    @RequestMapping(
            value = {"/confirm", "/resend"},
            method = RequestMethod.OPTIONS)
    public void optionsNotAllowed() {
        throw new BusinessException(ErrorCode.METHOD_NOT_ALLOWED);
    }
}
