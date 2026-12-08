package com.learn.app.support;

import org.flywaydb.core.Flyway;

/**
 * 测试库结构重建：每次调用都 {@code clean + migrate}。
 *
 * <p>调用时机由 {@link DatabaseResetExtension} 负责：每个 {@code @SpringBootTest} 测试类开始前执行一次。之所以按类而不是按
 * JVM：数据库现在是跨进程共享的真实库，用例之间的数据会互相影响，只有每个类从空结构开始才能保持既有断言口径。
 *
 * <p>连接参数与 {@code src/test/resources/config/application.yml} 的默认值保持一致；两处都要改时同步修改。
 */
public final class DatabaseReset {

    private static final String DEFAULT_URL =
            "jdbc:mysql://localhost:3306/wanderchina_test"
                    + "?useUnicode=true&characterEncoding=utf8&connectionTimeZone=UTC"
                    + "&forceConnectionTimeZoneToSession=true"
                    + "&sslMode=DISABLED&allowPublicKeyRetrieval=true";

    private DatabaseReset() {}

    public static void reset() {
        Flyway flyway =
                Flyway.configure()
                        .dataSource(url(), username(), password())
                        .locations("classpath:db/migration")
                        .cleanDisabled(false)
                        .load();
        flyway.clean();
        flyway.migrate();
    }

    private static String url() {
        return envOrDefault("DB_TEST_URL", DEFAULT_URL);
    }

    private static String username() {
        return require("DB_USERNAME");
    }

    private static String password() {
        return require("DB_PASSWORD");
    }

    private static String envOrDefault(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String require(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少环境变量 " + name + "：测试库连接参数与主配置同源，必须由环境注入");
        }
        return value;
    }
}
