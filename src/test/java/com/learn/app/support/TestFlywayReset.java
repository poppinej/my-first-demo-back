package com.learn.app.support;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;

/**
 * 测试上下文的 Flyway 策略：每次建上下文先 {@code clean} 再 {@code migrate}。
 *
 * <p>为什么必须放在这一步：Spring 测试上下文在 {@code SpringExtension.beforeAll} 里创建，Flyway
 * 的校验和比对也发生在那一刻。只要本地测试库残留旧结构（例如开发期改过已执行过的 V1），校验会直接失败， 而 JUnit 的 {@code BeforeAllCallback}
 * 在声明式扩展之后才执行，来不及先把库清空。
 *
 * <p>只存在于测试 classpath，并由 {@code
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports} 注册，生产包不会加载它。
 * {@code clean} 需要 {@code spring.flyway.clean-disabled=false}，由 {@code config/application.yml} 提供。
 */
@AutoConfiguration(before = FlywayAutoConfiguration.class)
@ConditionalOnClass(Flyway.class)
public class TestFlywayReset {

    @Bean
    public FlywayMigrationStrategy cleanThenMigrate() {
        return flyway -> {
            flyway.clean();
            flyway.migrate();
        };
    }
}
