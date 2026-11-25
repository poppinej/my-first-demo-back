package com.learn.app.controller;

import com.learn.app.common.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 健康检查示例接口：脚手架唯一与业务沾边的垂直切片，连同 {@link HealthStatus} 可整体删除。 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final String appName;
    private final String version;

    public HealthController(
            @Value("${spring.application.name:learn-app}") String appName,
            @Value("${app.version:dev}") String version) {
        this.appName = appName;
        this.version = version;
    }

    @GetMapping("/health")
    public ApiResponse<HealthStatus> health() {
        return ApiResponse.ok(new HealthStatus("UP", appName, version));
    }
}
