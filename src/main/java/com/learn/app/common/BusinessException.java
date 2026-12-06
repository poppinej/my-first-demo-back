package com.learn.app.common;

/** 受控业务异常：携带错误码与可直接展示的中文提示，可选附带 data 载荷。 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Object data;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.message(), null);
    }

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BusinessException(ErrorCode errorCode, String message, Object data) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** 随错误一起返回的 {@code data}；无载荷时为 {@code null}。 */
    public Object data() {
        return data;
    }
}
