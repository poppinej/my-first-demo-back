package com.learn.app.controller;

import com.learn.app.common.ApiResponse;
import com.learn.app.common.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 接管容器级 {@code /error}，让未经过 MVC 异常处理链的错误同样返回统一响应体。
 *
 * <p>与 {@code GlobalExceptionHandler} 的分工：本类处理过滤器、Servlet 容器等 MVC 之外的错误， 后者处理控制器内部抛出的异常。两者共用同一套
 * {@link ErrorCode}。
 *
 * <p>对契约隐藏：它是容器兜底出口，不是可调用的业务接口。
 */
@Hidden
@RestController
public class ApiErrorController implements ErrorController {

    @RequestMapping("/error")
    public ResponseEntity<ApiResponse<Void>> handle(HttpServletRequest request) {
        Object statusAttribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status =
                statusAttribute instanceof Integer value
                        ? value
                        : HttpStatus.INTERNAL_SERVER_ERROR.value();
        return ResponseEntity.status(status).body(ApiResponse.error(toErrorCode(status)));
    }

    private ErrorCode toErrorCode(int status) {
        if (status == HttpStatus.NOT_FOUND.value()) {
            return ErrorCode.NOT_FOUND;
        }
        if (status < HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            return ErrorCode.INVALID_PARAM;
        }
        return ErrorCode.INTERNAL_ERROR;
    }
}
