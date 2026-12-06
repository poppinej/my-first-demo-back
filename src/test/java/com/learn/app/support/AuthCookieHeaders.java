package com.learn.app.support;

import java.util.List;

/** 断言 {@code Set-Cookie} 响应头的小工具：按名字取头、取原值、判断是否为清除型。 */
public final class AuthCookieHeaders {

    private AuthCookieHeaders() {}

    public static String header(List<String> headers, String name) {
        return headers.stream()
                .filter(header -> header.startsWith(name + "="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少 cookie: " + name));
    }

    public static String value(String header) {
        return header.substring(header.indexOf('=') + 1, header.indexOf(';'));
    }

    /** 清除型 cookie 的判据：{@code Max-Age=0}。 */
    public static boolean isClearing(String header) {
        return header.contains("Max-Age=0");
    }

    public static boolean contains(List<String> headers, String name) {
        return headers.stream().anyMatch(header -> header.startsWith(name + "="));
    }
}
