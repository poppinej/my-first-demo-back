package com.learn.app.config;

import com.learn.app.mcp.LocalInfoService;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 向 MCP Server 暴露的工具集合；新增 MCP 工具时把对应 Service 加入 toolObjects。 */
@Configuration
public class McpConfig {

    @Bean
    ToolCallbackProvider localInfoTools(LocalInfoService localInfoService) {
        return MethodToolCallbackProvider.builder().toolObjects(localInfoService).build();
    }
}
