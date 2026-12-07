package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learn.app.auth.mail.DevMailbox;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.UserStore;
import com.learn.app.auth.store.VerificationCodeRecord;
import com.learn.app.auth.store.VerificationCodeStore;
import com.learn.app.support.AuthUserFixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 验收 auth-email-verification：重发对一切邮箱状态沉默成功，冷却期内不换码。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class VerificationControllerResendTest {

    private static final String PASSWORD = "password123";
    private static final Pattern SIX_DIGITS = Pattern.compile("\\d{6}");

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private VerificationCodeStore codes;
    @Autowired private DevMailbox mailbox;

    @Test
    @DisplayName("未知、已注销、已激活、未验证都返回 200 且 data=null，只有未验证发信")
    void staysSilentForEveryAccountState() throws Exception {
        Instant now = Instant.now();
        users.save(
                AuthUserFixtures.deleted(
                        "9101", "resend-gone@example.com", passwords.hash(PASSWORD), now));
        users.save(
                AuthUserFixtures.active(
                        "9102", "resend-active@example.com", passwords.hash(PASSWORD), now));
        users.save(
                AuthUserFixtures.unverified(
                        "9103", "resend-fresh@example.com", passwords.hash(PASSWORD), now));

        List<MvcResult> results =
                List.of(
                        respond("resend-ghost@example.com"),
                        respond("resend-gone@example.com"),
                        respond("resend-active@example.com"),
                        respond("resend-fresh@example.com"));

        assertThat(results)
                .allSatisfy(
                        result -> {
                            assertThat(result.getResponse().getStatus()).isEqualTo(200);
                            assertThat(result.getResponse().getContentAsString())
                                    .isEqualTo("{\"code\":0,\"message\":\"ok\",\"data\":null}");
                        });
        assertThat(mailsFor("resend-fresh@example.com")).hasSize(1);
        assertThat(mailsFor("resend-ghost@example.com")).isEmpty();
        assertThat(mailsFor("resend-gone@example.com")).isEmpty();
        assertThat(mailsFor("resend-active@example.com")).isEmpty();
    }

    @Test
    @DisplayName("冷却期内不新增邮件，旧码仍可确认")
    void withinCooldownKeepsOldCode() throws Exception {
        String email = "resend-cooldown@example.com";
        seedUnverified(email);
        seedCode(email, "123456", Instant.now().minus(Duration.ofSeconds(30)));

        respond(email);

        assertThat(mailsFor(email)).isEmpty();
        mockMvc.perform(
                        post("/api/auth/verify/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + email + "\",\"code\":\"123456\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("冷却结束后重发换码，旧码失效")
    void afterCooldownReplacesCode() throws Exception {
        String email = "resend-renew@example.com";
        seedUnverified(email);
        seedCode(email, "123456", Instant.now().minus(Duration.ofSeconds(61)));

        respond(email);

        List<DevMailbox.MailMessage> mails = mailsFor(email);
        assertThat(mails).hasSize(1);
        String fresh = extractCode(mails.get(0).body());

        mockMvc.perform(
                        post("/api/auth/verify/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + email + "\",\"code\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));

        mockMvc.perform(
                        post("/api/auth/verify/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"" + email + "\",\"code\":\"" + fresh + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("重发按 trim + 小写归一邮箱")
    void normalizesEmailBeforeLookup() throws Exception {
        String email = "resend-normal@example.com";
        seedUnverified(email);

        respond("  Resend-Normal@Example.com ");

        assertThat(mailsFor(email)).hasSize(1);
    }

    @Test
    @DisplayName("GET / OPTIONS 返回 405 / 40500")
    void rejectsNonPostMethods() throws Exception {
        mockMvc.perform(get("/api/auth/verify/resend"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500));
        mockMvc.perform(options("/api/auth/verify/resend"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500));
    }

    private MvcResult respond(String email) throws Exception {
        return mockMvc.perform(
                        post("/api/auth/verify/resend")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + email + "\"}"))
                .andReturn();
    }

    private void seedUnverified(String email) {
        users.save(
                AuthUserFixtures.unverified(
                        String.valueOf(email.hashCode()),
                        email,
                        passwords.hash(PASSWORD),
                        Instant.now()));
    }

    private void seedCode(String email, String code, Instant issuedAt) {
        codes.issue(
                new VerificationCodeRecord(
                        email,
                        passwords.hash(code),
                        Instant.now().plus(Duration.ofMinutes(15)),
                        0,
                        issuedAt));
    }

    private List<DevMailbox.MailMessage> mailsFor(String email) {
        return mailbox.messages().stream().filter(message -> message.to().equals(email)).toList();
    }

    private static String extractCode(String body) {
        Matcher matcher = SIX_DIGITS.matcher(body);
        assertThat(matcher.find()).isTrue();
        return matcher.group();
    }
}
