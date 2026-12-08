package com.learn.app.common;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.lang.reflect.RecordComponent;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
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

    /** 受控业务异常：HTTP 状态与错误码都来自 {@link ErrorCode}，{@code data} 原样透出。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Object>> handleBusiness(BusinessException exception) {
        ErrorCode errorCode = exception.errorCode();
        return ResponseEntity.status(errorCode.status())
                .body(
                        ApiResponse.error(
                                errorCode.code(), exception.getMessage(), exception.data()));
    }

    /**
     * 乐观锁冲突：两个请求基于同一版本改同一行时，后提交者得到 409。
     *
     * <p>文案固定取 {@link ErrorCode#CONFLICT}：JPA 原始异常消息里带实体类名，不能直接对外。
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(
            OptimisticLockingFailureException exception) {
        log.info("并发更新冲突：{}", exception.getMostSpecificCause().getMessage());
        return ResponseEntity.status(ErrorCode.CONFLICT.status())
                .body(ApiResponse.error(ErrorCode.CONFLICT));
    }

    /** 路径或查询参数类型不匹配（如路径标识不是数字）：转为字段级明细，与 {@code @Valid} 失败同形。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<FieldViolationPayload>> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception) {
        List<FieldViolation> violations =
                List.of(new FieldViolation(exception.getName(), "参数格式不正确"));
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.status())
                .body(
                        ApiResponse.error(
                                ErrorCode.INVALID_PARAM, new FieldViolationPayload(violations)));
    }

    /** 方法参数校验失败（如 @Min/@Pattern）：同样转为 data.fields，与其他参数错误同形。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<FieldViolationPayload>> handleConstraintViolation(
            ConstraintViolationException exception) {
        List<FieldViolation> violations =
                exception.getConstraintViolations().stream()
                        .map(this::toViolation)
                        .sorted(Comparator.comparing(FieldViolation::field))
                        .toList();
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.status())
                .body(
                        ApiResponse.error(
                                ErrorCode.INVALID_PARAM, new FieldViolationPayload(violations)));
    }

    /**
     * 参数校验失败：返回字段级明细，便于前端直接标红。
     *
     * <p>顺序按目标 record 的组件声明顺序，而不是校验器的返回顺序——后者对 record 不保证稳定。
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldViolation> violations =
                orderByDeclaration(
                        exception.getBindingResult().getFieldErrors().stream()
                                .map(this::toViolation)
                                .toList(),
                        exception.getBindingResult().getTarget());
        return ResponseEntity.status(ErrorCode.INVALID_PARAM.status())
                .headers(headers)
                .body(
                        ApiResponse.error(
                                ErrorCode.INVALID_PARAM, new FieldViolationPayload(violations)));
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
        return new FieldViolation(componentName(error.getField()), error.getDefaultMessage());
    }

    /** 容器元素约束的路径形如 {@code tags[0].<list element>}，对外只保留 DTO 组件名。 */
    private String componentName(String field) {
        int bracket = field.indexOf('[');
        return bracket < 0 ? field : field.substring(0, bracket);
    }

    /** 按目标 record 的组件声明顺序重排字段级错误；非 record 目标保持原顺序，未匹配到组件名的字段排末尾并保留原相对顺序。 */
    private List<FieldViolation> orderByDeclaration(
            List<FieldViolation> violations, @Nullable Object target) {
        if (target == null || !target.getClass().isRecord()) {
            return violations;
        }
        RecordComponent[] components = target.getClass().getRecordComponents();
        Map<String, Integer> declaredAt = new HashMap<>();
        for (int index = 0; index < components.length; index++) {
            declaredAt.put(components[index].getName(), index);
        }
        return violations.stream()
                .sorted(
                        Comparator.comparingInt(
                                violation ->
                                        declaredAt.getOrDefault(
                                                violation.field(), Integer.MAX_VALUE)))
                .toList();
    }

    /** 方法参数校验的路径是「方法名.参数名」，对外只保留叶子段作为字段名。 */
    private FieldViolation toViolation(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath().toString();
        int lastDot = path.lastIndexOf('.');
        return new FieldViolation(
                lastDot >= 0 ? path.substring(lastDot + 1) : path, violation.getMessage());
    }

    /** 把 MVC 标准异常的状态映射到同段位的错误码，未覆盖的状态回落通用码。 */
    private ErrorCode toErrorCode(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 401 -> ErrorCode.UNAUTHORIZED;
            case 403 -> ErrorCode.FORBIDDEN;
            case 404 -> ErrorCode.NOT_FOUND;
            case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
            case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 423 -> ErrorCode.LOCKED;
            default ->
                    statusCode.is4xxClientError()
                            ? ErrorCode.INVALID_PARAM
                            : ErrorCode.INTERNAL_ERROR;
        };
    }
}
