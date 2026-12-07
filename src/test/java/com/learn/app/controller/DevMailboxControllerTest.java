package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learn.app.auth.mail.DevMailbox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 验收 auth-email-verification：dev 下可读发件箱，且倒序返回。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class DevMailboxControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private DevMailbox mailbox;

    @Test
    @DisplayName("dev profile 下返回 200 与倒序邮件")
    void returnsNewestFirstUnderDevProfile() throws Exception {
        mailbox.send("older@example.com", "111111");
        mailbox.send("newer@example.com", "222222");

        mockMvc.perform(get("/api/dev/mailbox"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                // 上下文在同一 profile 下被多个测试类共享，发件箱可能已有残留邮件；只断言最新两封。
                .andExpect(jsonPath("$.data[0].to").value("newer@example.com"))
                .andExpect(
                        jsonPath("$.data[0].body")
                                .value(org.hamcrest.Matchers.containsString("222222")))
                .andExpect(jsonPath("$.data[0].sentAt").isNotEmpty())
                .andExpect(jsonPath("$.data[1].to").value("older@example.com"));
    }
}

/** 验收 auth-email-verification：非 dev 上下文不注册发件箱，端点回 404/40400。 */
@SpringBootTest
@AutoConfigureMockMvc
class DevMailboxControllerAbsentTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ApplicationContext context;

    @Test
    @DisplayName("非 dev 上下文返回 404 与 40400")
    void returnsNotFoundOutsideDevProfile() throws Exception {
        assertThat(context.getBeanNamesForType(DevMailbox.class)).isEmpty();

        mockMvc.perform(get("/api/dev/mailbox"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40400));
    }
}
