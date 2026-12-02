package com.learn.app.common;

import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 全局异常出口。所有错误都从这里转成统一响应体，响应中不包含异常类名、堆栈或 SQL 片段。
 *
 * <p>继承 {@link ResponseEntityExceptionHandler} 是为了让 404、405、415 等 MVC 标准异常也走统一结构， 而不是被兜底处理器一律变成
 * 500。
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 受控业务异常：HTTP 状态与错误码都来自 {@link ErrorCode}。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException exception) {
        ErrorCode errorCode = exception.errorCode();
        return ResponseEntity.status(errorCode.status())
                .body(ApiResponse.<Void>error(errorCode.code(), exception.getMessage(), null));
    }

    /** 方法参数校验失败（如 @Min/@Pattern）：转为可选展示的参数级错误。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(
            ConstraintViolationException exception) {
        String message =
                exception.getConstraintViolations().stream()
                        .map(
                                violation ->
                                        violation.getPropertyPath() + " " + violation.getMessage())
                        .sorted()
                        .collect(Collectors.joining("；"));
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.status())
                .body(ApiResponse.<Void>error(ErrorCode.INVALID_PARAM.code(), message, null));
    }

    /** 参数校验失败：返回字段级明细，便于前端直接标红。 */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldViolation> violations =
                exception.getBindingResult().getFieldErrors().stream()
                        .map(this::toViolation)
                        .toList();
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.status())
                .headers(headers)
                .body(ApiResponse.error(ErrorCode.INVALID_PARAM, violations));
    }

    /** MVC 标准异常（404、405、415、请求体不可读等）统一转成响应体。 */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception,
            @Nullable Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("请求处理失败：{}", statusCode, exception);
        }
        return ResponseEntity.status(statusCode)
                .headers(headers)
                .body(ApiResponse.error(toErrorCode(statusCode)));
    }

    /** 兜底：未捕获异常只记录到日志，对外只给通用错误码。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception exception) {
        log.error("未捕获异常", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(ErrorCode.INTERNAL_ERROR));
    }

    private FieldViolation toViolation(FieldError error) {
        return new FieldViolation(error.getField(), error.getDefaultMessage());
    }

    private ErrorCode toErrorCode(HttpStatusCode statusCode) {
        if (statusCode.value() == HttpStatus.NOT_FOUND.value()) {
            return ErrorCode.NOT_FOUND;
        }
        if (statusCode.is4xxClientError()) {
            return ErrorCode.INVALID_PARAM;
        }
        return ErrorCode.INTERNAL_ERROR;
    }
}
