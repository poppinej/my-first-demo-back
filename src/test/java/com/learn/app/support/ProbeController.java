package com.learn.app.support;

import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仅用于测试的探针控制器，随测试类路径加载，不进入生产包。
 *
 * <p>它只提供 api-convention 验收所需的最小输入：成功、受控异常、未捕获异常、参数校验。
 *
 * <p>对契约隐藏：它是测试夹具，不是对外端点。
 */
@Hidden
@RestController
@RequestMapping("/api/probe")
@Validated
public class ProbeController {

    public record Value(String value) {}

    public record CreateRequest(@NotBlank(message = "名称不能为空") String name) {}

    /** 声明顺序 title -> content -> status；三者的字母序不同，用于验证错误按声明顺序排列。 */
    public record OrderedRequest(
            @NotBlank(message = "title 不能为空") String title,
            @NotBlank(message = "content 不能为空") String content,
            @NotBlank(message = "status 不能为空") String status) {}

    @GetMapping("/ok")
    public ApiResponse<Value> ok() {
        return ApiResponse.ok(new Value("hello"));
    }

    @GetMapping("/business")
    public ApiResponse<Void> business() {
        throw new BusinessException(ErrorCode.INVALID_PARAM, "名称不合法");
    }

    @GetMapping("/forbidden")
    public ApiResponse<Void> forbidden() {
        throw new BusinessException(ErrorCode.POST_FORBIDDEN);
    }

    @GetMapping("/comment-forbidden")
    public ApiResponse<Void> commentForbidden() {
        throw new BusinessException(ErrorCode.COMMENT_FORBIDDEN);
    }

    @GetMapping("/assistant-unavailable")
    public ApiResponse<Void> assistantUnavailable() {
        throw new BusinessException(ErrorCode.ASSISTANT_UNAVAILABLE);
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("boom: select * from user_secret");
    }

    /** 模拟乐观锁冲突：真实来源是 JPA 在版本不匹配时抛出的同名异常。 */
    @GetMapping("/conflict")
    public ApiResponse<Void> conflict() {
        throw new OptimisticLockingFailureException(
                "Row was updated or deleted by another transaction (entity: PostEntity)");
    }

    @PostMapping("/validate")
    public ApiResponse<Void> validate(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.ok(null);
    }

    @GetMapping("/bounded")
    public ApiResponse<Value> bounded(@RequestParam @Min(1) @Max(10) int size) {
        return ApiResponse.ok(new Value("size=" + size));
    }

    @PostMapping("/ordered")
    public ApiResponse<Void> ordered(@Valid @RequestBody OrderedRequest request) {
        return ApiResponse.ok(null);
    }
}
