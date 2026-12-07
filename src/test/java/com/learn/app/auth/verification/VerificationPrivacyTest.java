package com.learn.app.auth.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.learn.app.auth.mail.DevMailbox;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 验收 auth-email-verification：注册、重发、确认的响应与日志都不出现验证码明文。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class VerificationPrivacyTest {

    private static final Pattern SIX_DIGITS = Pattern.compile("\\d{6}");
    private static final String EMAIL = "privacy@example.com";

    @Autowired private MockMvc mockMvc;
    @Autowired private DevMailbox mailbox;

    @Test
    @DisplayName("三个端点的响应体与捕获日志均不含 6 位明文")
    void responsesAndLogsNeverContainPlainCode() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        MvcResult registered;
        MvcResult resent;
        MvcResult confirmed;
        try {
            registered =
                    mockMvc.perform(
                                    post("/api/auth/register")
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                    "{\"email\":\""
                                                            + EMAIL
                                                            + "\",\"password\":\"password123\"}"))
                            .andReturn();
            String code = latestCode(EMAIL);
            resent =
                    mockMvc.perform(
                                    post("/api/auth/verify/resend")
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content("{\"email\":\"" + EMAIL + "\"}"))
                            .andReturn();
            confirmed =
                    mockMvc.perform(
                                    post("/api/auth/verify/confirm")
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                    "{\"email\":\""
                                                            + EMAIL
                                                            + "\",\"code\":\""
                                                            + code
                                                            + "\"}"))
                            .andReturn();

            assertThat(registered.getResponse().getStatus()).isEqualTo(200);
            assertThat(resent.getResponse().getStatus()).isEqualTo(200);
            assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
            assertThat(code).matches("\\d{6}");

            assertThat(List.of(registered, resent, confirmed))
                    .allSatisfy(
                            result ->
                                    assertThat(result.getResponse().getContentAsString())
                                            .doesNotContain(code));
            assertThat(appender.list)
                    .isNotEmpty()
                    .allSatisfy(
                            event -> assertThat(event.getFormattedMessage()).doesNotContain(code));
        } finally {
            root.detachAppender(appender);
        }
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
}
