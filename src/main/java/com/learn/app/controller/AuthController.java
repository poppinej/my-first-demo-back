package com.learn.app.controller;

import com.learn.app.auth.dto.AuthCredentialsRequest;
import com.learn.app.auth.dto.AuthUserResponse;
import com.learn.app.auth.security.AuthCookies;
import com.learn.app.auth.service.AuthService;
import com.learn.app.auth.verification.VerificationService;
import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 认证端点：只接受 POST 与 JSON，错误一律由全局异常出口统一成形。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final VerificationService verificationService;
    private final AuthCookies cookies;

    public AuthController(
            AuthService authService, VerificationService verificationService, AuthCookies cookies) {
        this.authService = authService;
        this.verificationService = verificationService;
        this.cookies = cookies;
    }

    /** 注册不签发会话：响应体只有统一信封，响应头不含任何 {@code Set-Cookie}。 */
    @PostMapping(value = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<Void> register(@Valid @RequestBody AuthCredentialsRequest request) {
        authService.register(request.email(), request.password());
        // 仅未验证账号会真正签发：已激活、已注销与不存在邮箱都不发信，响应保持沉默。
        verificationService.issueIfEligible(request.email());
        return ApiResponse.ok(null);
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<Void>> login(
            @Valid @RequestBody AuthCredentialsRequest request, HttpServletRequest httpRequest) {
        AuthService.IssuedTokens issued = authService.login(request.email(), request.password());
        return session(issued, cookies.isSecureRequest(httpRequest));
    }

    /**
     * 续期。失败一定是 401，且必须同时清除两枚 cookie：调用方无法区分缺失、过期、重放与注销。
     *
     * <p>这里自行捕获而不交给全局出口，是因为只有续期端点的失败路径才允许清 refresh。
     */
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Void>> refresh(
            @CookieValue(name = AuthCookies.REFRESH_NAME, required = false) String refreshToken,
            HttpServletRequest httpRequest) {
        boolean secure = cookies.isSecureRequest(httpRequest);
        try {
            return session(authService.refresh(refreshToken), secure);
        } catch (BusinessException failure) {
            return ResponseEntity.status(failure.errorCode().status())
                    .header(HttpHeaders.SET_COOKIE, cookies.clearedAccess(secure).toString())
                    .header(HttpHeaders.SET_COOKIE, cookies.clearedRefresh(secure).toString())
                    .body(
                            errorEnvelope(
                                    failure.errorCode().code(),
                                    failure.getMessage(),
                                    failure.data()));
        }
    }

    /**
     * 登出。任意凭证状态都返回 200：不校验账号状态与 access，只撤销 refresh 族并下发两枚清除型 cookie。
     *
     * <p>不交给全局异常出口：清除型 cookie 必须随成功响应下发，这里无条件构造 200。
     */
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @CookieValue(name = AuthCookies.REFRESH_NAME, required = false) String refreshToken,
            HttpServletRequest httpRequest) {
        authService.logout(refreshToken);
        boolean secure = cookies.isSecureRequest(httpRequest);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clearedAccess(secure).toString())
                .header(HttpHeaders.SET_COOKIE, cookies.clearedRefresh(secure).toString())
                .body(ApiResponse.ok(null));
    }

    /** 当前用户。401 只清 access，refresh 必须留着——否则一次 access 过期就等于登出。 */
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AuthUserResponse>> me(
            @CookieValue(name = AuthCookies.ACCESS_NAME, required = false) String accessToken,
            HttpServletRequest httpRequest) {
        boolean secure = cookies.isSecureRequest(httpRequest);
        try {
            return ResponseEntity.ok(ApiResponse.ok(authService.currentUser(accessToken)));
        } catch (BusinessException failure) {
            ResponseEntity.BodyBuilder builder =
                    ResponseEntity.status(failure.errorCode().status());
            if (failure.errorCode() == ErrorCode.UNAUTHORIZED) {
                builder.header(HttpHeaders.SET_COOKIE, cookies.clearedAccess(secure).toString());
            }
            return builder.body(
                    errorEnvelope(
                            failure.errorCode().code(), failure.getMessage(), failure.data()));
        }
    }

    private ResponseEntity<ApiResponse<Void>> session(
            AuthService.IssuedTokens issued, boolean secure) {
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookies.access(issued.accessToken(), secure).toString())
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookies.refresh(issued.refreshToken(), secure).toString())
                .body(ApiResponse.ok(null));
    }

    /**
     * 错误分支的 {@code data} 形态随错误码而异（{@code null} 或 {@code retryAfterSeconds}），而契约只描述成功载荷。
     *
     * <p>这里用原始类型赋值避开运行期 checkcast：载荷原样传递，不因类型收窄而被替换或抛错。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> ApiResponse<T> errorEnvelope(int code, String message, Object data) {
        return (ApiResponse) ApiResponse.error(code, message, data);
    }
}
