package com.learn.app.auth.dev;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.InMemoryUserStore;
import com.learn.app.auth.store.UserStore;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** 验收 auth-dev-seed：只有 dev profile 才装配种子组件。 */
class DevSeedAccountConfigurationTest {

    private AnnotationConfigApplicationContext context(String... profiles) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles(profiles);
        context.registerBean(UserStore.class, InMemoryUserStore::new);
        context.registerBean(PasswordService.class, PasswordService::new);
        context.registerBean(Clock.class, Clock::systemUTC);
        context.register(DevSeedAccountConfiguration.class);
        context.refresh();
        return context;
    }

    @Test
    @DisplayName("dev profile 下注册且只注册一个种子 runner")
    void registersRunnerOnlyOnDevProfile() {
        try (AnnotationConfigApplicationContext context = context("dev")) {
            assertThat(context.getBeansOfType(ApplicationRunner.class)).hasSize(1);
            assertThat(context.getBean(DevSeedAccountProperties.class).email())
                    .isEqualTo("demo@example.com");
            assertThat(context.getBean(DevSeedAccountProperties.class).password())
                    .isEqualTo("Password123");
        }
    }

    @Test
    @DisplayName("默认 profile 下不注册任何种子 runner")
    void registersNothingWithoutDevProfile() {
        try (AnnotationConfigApplicationContext context = context()) {
            assertThat(context.getBeansOfType(ApplicationRunner.class)).isEmpty();
        }
    }

    @Test
    @DisplayName("其它 profile（prod）同样不注册种子 runner")
    void registersNothingOnOtherProfiles() {
        try (AnnotationConfigApplicationContext context = context("prod")) {
            assertThat(context.getBeansOfType(ApplicationRunner.class)).isEmpty();
        }
    }
}
