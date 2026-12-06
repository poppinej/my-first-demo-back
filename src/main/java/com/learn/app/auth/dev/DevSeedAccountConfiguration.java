package com.learn.app.auth.dev;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.UserStore;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 仅在 {@code dev} profile 下装配种子账号。
 *
 * <p>用 profile 而不是配置开关做闸门：误触发的前提变成「部署时把 dev 写进启动参数」， 比忘关某个 {@code enabled} 更显眼。默认 profile
 * 的装配结果与不启用本能力时完全一致。
 */
@Configuration
@Profile("dev")
@EnableConfigurationProperties(DevSeedAccountProperties.class)
public class DevSeedAccountConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DevSeedAccountConfiguration.class);

    /** 启动时执行一次；日志只打邮箱与收敛结果，绝不打口令。 */
    @Bean
    public ApplicationRunner devSeedAccountRunner(
            UserStore users,
            PasswordService passwords,
            Clock clock,
            DevSeedAccountProperties properties) {
        DevSeedAccount seeder = new DevSeedAccount(users, passwords, clock, properties);
        return args -> {
            boolean written = seeder.seed();
            log.info("dev 种子账号{}：{}", written ? "已就绪" : "已激活，未改动", seeder.email());
        };
    }
}
