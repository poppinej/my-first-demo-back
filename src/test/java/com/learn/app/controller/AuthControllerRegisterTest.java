package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learn.app.auth.mail.DevMailbox;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthUserFixtures;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 验收 auth-api：注册不发 cookie，三条路径响应一致，字段错误指向具体字段。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class AuthControllerRegisterTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private DevMailbox mailbox;

    private MvcResult register(String email, String password) throws Exception {
        String body = "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
        return mockMvc.perform(
                        post("/api/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andReturn();
    }

    @Test
    @DisplayName("全新邮箱注册：200 / code 0 / data null / 无 Set-Cookie，账号为未验证")
    void createsUnverifiedAccountWithoutCookie() throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/register")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"email\":\"newcomer@example.com\",\"password\":\"password123\"}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(0))
                        .andExpect(jsonPath("$.data").doesNotExist())
                        .andReturn();

        assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("token");
        assertThat(users.findByEmail("newcomer@example.com").orElseThrow().status())
                .isEqualTo(UserStatus.EMAIL_UNVERIFIED);
    }

    @Test
    @DisplayName("邮箱格式不合法：400 / 40000，字段指向 email")
    void rejectsMalformedEmail() throws Exception {
        MvcResult result = register("not-an-email", "password123");

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString())
                .contains("\"code\":40000")
                .contains("\"field\":\"email\"");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("超出 254 字符的邮箱：400 / 40000，字段指向 email")
    void rejectsTooLongEmail() throws Exception {
        String longEmail = "a".repeat(255 - "@example.com".length()) + "@example.com";

        MvcResult result = register(longEmail, "password123");

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"email\"");
    }

    @Test
    @DisplayName("7 位密码：400 / 40000，字段指向 password")
    void rejectsShortPassword() throws Exception {
        mockMvc.perform(
                        post("/api/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"shorty@example.com\",\"password\":\"1234567\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field").value("password"));
    }

    @Test
    @DisplayName("全新 / 已注册 / 已注销三类邮箱的注册响应逐字节一致")
    void threeKindsOfEmailShareIdenticalResponse() throws Exception {
        MvcResult fresh = register("triple@example.com", "password123");
        MvcResult existing = register("  TRIPLE@example.com ", "another-pass-1");

        users.save(
                AuthUserFixtures.deleted(
                        "9990", "gone@example.com", passwords.hash("password123"), Instant.now()));
        MvcResult deleted = register("gone@example.com", "password123");

        assertThat(fresh.getResponse().getStatus()).isEqualTo(200);
        assertThat(existing.getResponse().getStatus()).isEqualTo(200);
        assertThat(deleted.getResponse().getStatus()).isEqualTo(200);
        assertThat(existing.getResponse().getContentAsString())
                .isEqualTo(fresh.getResponse().getContentAsString());
        assertThat(deleted.getResponse().getContentAsString())
                .isEqualTo(fresh.getResponse().getContentAsString());
        assertThat(existing.getResponse().getHeaders("Set-Cookie")).isEmpty();
        assertThat(deleted.getResponse().getHeaders("Set-Cookie")).isEmpty();

        AuthUser kept = users.findByEmail("triple@example.com").orElseThrow();
        assertThat(passwords.matches("password123", kept.passwordHash())).isTrue();
        assertThat(passwords.matches("another-pass-1", kept.passwordHash())).isFalse();
        assertThat(users.findByEmail("gone@example.com").orElseThrow().status())
                .isEqualTo(UserStatus.DELETED);
    }

    @Test
    @DisplayName("全新邮箱注册后发件箱新增一封验证邮件")
    void sendsVerificationMailForNewAccount() throws Exception {
        register("mail-fresh@example.com", "password123");

        assertThat(mailsTo("mail-fresh@example.com")).hasSize(1);
    }

    @Test
    @DisplayName("已激活邮箱注册不新增验证邮件")
    void doesNotSendMailForActiveAccount() throws Exception {
        users.save(
                AuthUserFixtures.active(
                        "9991",
                        "mail-active@example.com",
                        passwords.hash("password123"),
                        Instant.now()));

        register("mail-active@example.com", "password123");

        assertThat(mailsTo("mail-active@example.com")).isEmpty();
    }

    private java.util.List<DevMailbox.MailMessage> mailsTo(String email) {
        return mailbox.messages().stream().filter(message -> message.to().equals(email)).toList();
    }
}
