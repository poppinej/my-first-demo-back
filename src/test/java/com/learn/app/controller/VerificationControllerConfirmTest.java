package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learn.app.auth.mail.DevMailbox;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.auth.store.VerificationCodeRecord;
import com.learn.app.auth.store.VerificationCodeStore;
import com.learn.app.auth.verification.VerificationService;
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

/** 验收 auth-email-verification：确认端点的成功路径、五类失败同形与媒体类型/方法约束。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class VerificationControllerConfirmTest {

    private static final String PASSWORD = "password123";
    private static final Pattern SIX_DIGITS = Pattern.compile("\\d{6}");

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private VerificationCodeStore codes;
    @Autowired private VerificationService verificationService;
    @Autowired private DevMailbox mailbox;

    @Test
    @DisplayName("正确码 200 且无 Set-Cookie，激活后用原密码登录成功")
    void confirmsAndActivatesAccount() throws Exception {
        String email = "confirm-ok@example.com";
        seedUnverified(email);
        verificationService.issueIfEligible(email);
        String code = latestCode(email);

        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/verify/confirm")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body(email, code)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(0))
                        .andExpect(jsonPath("$.data").doesNotExist())
                        .andReturn();

        assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
        assertThat(users.findByEmail(email).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);

        MvcResult login =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"email\":\""
                                                        + email
                                                        + "\",\"password\":\""
                                                        + PASSWORD
                                                        + "\"}"))
                        .andExpect(status().isOk())
                        .andReturn();
        assertThat(login.getResponse().getHeaders("Set-Cookie")).hasSize(2);
    }

    @Test
    @DisplayName("未知、已注销、过期、已作废、错误码五类失败逐字节一致")
    void failureModesShareOneResponse() throws Exception {
        Instant now = Instant.now();
        users.save(
                AuthUserFixtures.deleted(
                        "9001", "confirm-gone@example.com", passwords.hash(PASSWORD), now));

        MvcResult unknown = respond("confirm-ghost@example.com", "123456");
        MvcResult deleted = respond("confirm-gone@example.com", "123456");

        seedUnverified("confirm-expired@example.com");
        codes.issue(
                new VerificationCodeRecord(
                        "confirm-expired@example.com",
                        passwords.hash("123456"),
                        now.minus(Duration.ofMinutes(1)),
                        0,
                        now.minus(Duration.ofMinutes(16))));
        MvcResult expired = respond("confirm-expired@example.com", "123456");

        seedUnverified("confirm-burned@example.com");
        codes.issue(
                new VerificationCodeRecord(
                        "confirm-burned@example.com",
                        passwords.hash("123456"),
                        now.plus(Duration.ofMinutes(14)),
                        4,
                        now));
        respond("confirm-burned@example.com", "654321");
        MvcResult burned = respond("confirm-burned@example.com", "123456");

        seedUnverified("confirm-typo@example.com");
        verificationService.issueIfEligible("confirm-typo@example.com");
        MvcResult mismatch =
                respond(
                        "confirm-typo@example.com",
                        wrongCode(latestCode("confirm-typo@example.com")));

        List<MvcResult> failures = List.of(unknown, deleted, expired, burned, mismatch);
        assertThat(failures)
                .allSatisfy(
                        result -> {
                            assertThat(result.getResponse().getStatus()).isEqualTo(400);
                            assertThat(result.getResponse().getContentAsString())
                                    .isEqualTo(failures.get(0).getResponse().getContentAsString());
                            assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
                        });
        assertThat(failures.get(0).getResponse().getContentAsString()).contains("\"code\":40000");
    }

    @Test
    @DisplayName("表单编码返回 415 / 41500，且不改变账号状态")
    void rejectsFormEncodedBody() throws Exception {
        String email = "confirm-form@example.com";
        seedUnverified(email);

        mockMvc.perform(
                        post("/api/auth/verify/confirm")
                                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                .param("email", email)
                                .param("code", "123456"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(41500));

        assertThat(users.findByEmail(email).orElseThrow().status())
                .isEqualTo(UserStatus.EMAIL_UNVERIFIED);
    }

    @Test
    @DisplayName("非法 JSON 返回 400 / 40000，且无 Set-Cookie")
    void rejectsMalformedJson() throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/verify/confirm")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{not-json"))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value(40000))
                        .andReturn();

        assertThat(result.getResponse().getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("GET / OPTIONS 返回 405 / 40500")
    void rejectsNonPostMethod() throws Exception {
        mockMvc.perform(get("/api/auth/verify/confirm"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500));
        mockMvc.perform(options("/api/auth/verify/confirm"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(40500));
    }

    private MvcResult respond(String email, String code) throws Exception {
        return mockMvc.perform(
                        post("/api/auth/verify/confirm")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(email, code)))
                .andReturn();
    }

    private static String body(String email, String code) {
        return "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}";
    }

    private void seedUnverified(String email) {
        AuthUser user =
                AuthUserFixtures.unverified(
                        String.valueOf(email.hashCode()),
                        email,
                        passwords.hash(PASSWORD),
                        Instant.now());
        users.save(user);
    }

    private String latestCode(String email) {
        return mailbox.messages().stream()
                .filter(message -> message.to().equals(email))
                .findFirst()
                .map(
                        message -> {
                            Matcher matcher = SIX_DIGITS.matcher(message.body());
                            assertThat(matcher.find()).isTrue();
                            return matcher.group();
                        })
                .orElseThrow(() -> new AssertionError("发件箱里没有 " + email + " 的邮件"));
    }

    private static String wrongCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }
}
