package com.learn.app.auth.security;

import com.learn.app.auth.AuthProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** 会话 cookie 的唯一构造点：属性只在这里定义，避免散落在各个端点上。 */
@Component
public class AuthCookies {

    public static final String ACCESS_NAME = "auth_token";
    public static final String REFRESH_NAME = "refresh_token";

    /** refresh 只随续期请求发送，不作用于整站。 */
    public static final String REFRESH_PATH = "/api/auth/refresh";

    private final AuthProperties properties;

    public AuthCookies(AuthProperties properties) {
        this.properties = properties;
    }

    public ResponseCookie access(String value, boolean secure) {
        return ResponseCookie.from(ACCESS_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(properties.accessTtl())
                .build();
    }

    public ResponseCookie refresh(String value, boolean secure) {
        return ResponseCookie.from(REFRESH_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path(REFRESH_PATH)
                .maxAge(properties.refreshTtl())
                .build();
    }

    /** 清除 access：仅受保护端点的 401 使用，{@code Max-Age=0}。 */
    public ResponseCookie clearedAccess(boolean secure) {
        return ResponseCookie.from(ACCESS_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(0)
                .build();
    }

    /** 清除 refresh：只允许续期端点的失败路径与 access 一起清。 */
    public ResponseCookie clearedRefresh(boolean secure) {
        return ResponseCookie.from(REFRESH_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path(REFRESH_PATH)
                .maxAge(0)
                .build();
    }

    /**
     * 是否按 HTTPS 下发 {@code Secure}。
     *
     * <p>反向代理之后请求本身是内网 http，浏览器侧才是 https，因此优先认 {@code X-Forwarded-Proto}， 缺失时退回请求协议，默认按 http 处理。
     */
    public boolean isSecureRequest(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-Proto");
        if (forwarded != null && !forwarded.isBlank()) {
            return "https".equalsIgnoreCase(forwarded.split(",")[0].trim());
        }
        return request.isSecure();
    }
}
