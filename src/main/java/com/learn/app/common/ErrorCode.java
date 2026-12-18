package com.learn.app.common;

import org.springframework.http.HttpStatus;

/**
 * 错误码：0 表示成功，4xxxx 表示客户端错误，5xxxx 表示服务端错误。
 *
 * <p>段位约定：{@code code} 的前三位必须与其对应的 HTTP 状态一致，不同状态不得映射到同一段位。
 */
public enum ErrorCode {
    INVALID_PARAM(40000, "参数不合法", HttpStatus.BAD_REQUEST),
    BUSINESS_ERROR(40001, "业务处理失败", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED(40100, "未登录或登录状态已失效", HttpStatus.UNAUTHORIZED),
    FORBIDDEN(40300, "当前账号不可用", HttpStatus.FORBIDDEN),
    POST_FORBIDDEN(40301, "无权操作该帖子", HttpStatus.FORBIDDEN),
    COMMENT_FORBIDDEN(40302, "无权删除该评论", HttpStatus.FORBIDDEN),
    NOT_FOUND(40400, "请求的资源不存在", HttpStatus.NOT_FOUND),
    CONFLICT(40900, "数据已被其他操作更新，请刷新后重试", HttpStatus.CONFLICT),
    METHOD_NOT_ALLOWED(40500, "不支持的请求方法", HttpStatus.METHOD_NOT_ALLOWED),
    UNSUPPORTED_MEDIA_TYPE(41500, "仅支持 application/json 请求", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    LOCKED(42300, "尝试次数过多，请稍后再试", HttpStatus.LOCKED),
    INTERNAL_ERROR(50000, "服务器内部错误", HttpStatus.INTERNAL_SERVER_ERROR),
    ASSISTANT_UNAVAILABLE(50300, "AI 助手暂时不可用，请稍后再试", HttpStatus.SERVICE_UNAVAILABLE);

    private final int code;
    private final String message;
    private final HttpStatus status;

    ErrorCode(int code, String message, HttpStatus status) {
        this.code = code;
        this.message = message;
        this.status = status;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }

    public HttpStatus status() {
        return status;
    }
}
