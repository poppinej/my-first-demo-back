package com.learn.app.mcp;

import java.net.InetAddress;
import java.time.Clock;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Service;

/** MCP 工具 get_local_info 的业务实现：只读，不访问数据库与外部服务。 */
@Service
public class LocalInfoService {

    static final String GREETING = "你好 我这边是mcp测试";
    private static final String UNKNOWN = "unknown";

    private final Clock clock;

    public LocalInfoService(Clock clock) {
        this.clock = clock;
    }

    @Tool(name = "get_local_info", description = "获取后端服务器本地信息：返回问候语、主机名、操作系统、JDK 版本与服务器当前时间")
    public LocalInfoResult getLocalInfo() {
        return new LocalInfoResult(
                GREETING,
                resolveHostname(),
                resolveOs(),
                blankToUnknown(System.getProperty("java.version")),
                clock.instant().toString());
    }

    private static String resolveHostname() {
        try {
            return blankToUnknown(InetAddress.getLocalHost().getHostName());
        } catch (Exception e) {
            return UNKNOWN;
        }
    }

    private static String resolveOs() {
        String name = blankToUnknown(System.getProperty("os.name"));
        String version = System.getProperty("os.version", "");
        return blankToUnknown((name + " " + version).trim());
    }

    private static String blankToUnknown(String value) {
        return value == null || value.isBlank() ? UNKNOWN : value.trim();
    }
}
