package com.learn.app.common;

import org.springframework.http.HttpStatus;

/** 错误码：0 表示成功，4xxxx 表示客户端错误，5xxxx 表示服务端错误。 */
public enum ErrorCode {
    INVALID_PARAM(40000, "参数不合法", HttpStatus.BAD_REQUEST),
    BUSINESS_ERROR(40001, "业务处理失败", HttpStatus.BAD_REQUEST),
    NOT_FOUND(40400, "请求的资源不存在", HttpStatus.NOT_FOUND),
    INTERNAL_ERROR(50000, "服务器内部错误", HttpStatus.INTERNAL_SERVER_ERROR);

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
