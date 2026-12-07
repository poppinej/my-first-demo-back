package com.learn.app.support;

import com.learn.app.common.ApiResponse;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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

    @GetMapping("/ok")
    public ApiResponse<Value> ok() {
        return ApiResponse.ok(new Value("hello"));
    }

    @GetMapping("/business")
    public ApiResponse<Void> business() {
        throw new BusinessException(ErrorCode.INVALID_PARAM, "名称不合法");
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("boom: select * from user_secret");
    }

    @PostMapping("/validate")
    public ApiResponse<Void> validate(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.ok(null);
    }

    @GetMapping("/bounded")
    public ApiResponse<Value> bounded(@RequestParam @Min(1) @Max(10) int size) {
        return ApiResponse.ok(new Value("size=" + size));
    }
}
