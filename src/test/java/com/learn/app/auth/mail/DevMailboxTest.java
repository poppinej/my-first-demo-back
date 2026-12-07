package com.learn.app.auth.mail;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.learn.app.auth.VerificationProperties;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** 验收 auth-email-verification：dev 发件箱的容量、顺序与「日志不含明文」。 */
class DevMailboxTest {

    private static final Instant START = Instant.parse("2026-12-07T00:00:00Z");

    private final MutableClock clock = new MutableClock(START);
    private final VerificationProperties properties =
            new VerificationProperties(Duration.ofMinutes(15), Duration.ofSeconds(60), 5, 50);
    private final DevMailbox mailbox = new DevMailbox(clock, properties);

    @Test
    @DisplayName("超过 50 封时丢弃最旧的，只保留最近 50 封")
    void keepsAtMostFiftyMailsDroppingOldest() {
        for (int i = 0; i <= 50; i++) {
            mailbox.send("user" + i + "@example.com", sixDigits(i));
            clock.advance(Duration.ofSeconds(1));
        }

        List<DevMailbox.MailMessage> messages = mailbox.messages();
        assertThat(messages).hasSize(50);
        assertThat(messages).noneMatch(message -> message.to().equals("user0@example.com"));
        assertThat(messages.get(0).to()).isEqualTo("user50@example.com");
    }

    @Test
    @DisplayName("读取按发送时间倒序")
    void readsNewestFirst() {
        mailbox.send("first@example.com", "111111");
        clock.advance(Duration.ofSeconds(5));
        mailbox.send("second@example.com", "222222");
        clock.advance(Duration.ofSeconds(5));
        mailbox.send("third@example.com", "333333");

        assertThat(mailbox.messages())
                .extracting(DevMailbox.MailMessage::to)
                .containsExactly("third@example.com", "second@example.com", "first@example.com");
    }

    @Test
    @DisplayName("每封邮件含收件邮箱、正文、发送时刻，正文含 6 位码")
    void capturesRecipientBodyAndSentAt() {
        mailbox.send("someone@example.com", "482913");

        DevMailbox.MailMessage message = mailbox.messages().get(0);
        assertThat(message.to()).isEqualTo("someone@example.com");
        assertThat(message.sentAt()).isEqualTo(START);
        assertThat(message.body()).contains("482913");
        assertThat(message.subject()).isNotBlank();
    }

    @Test
    @DisplayName("发件箱日志不出现验证码明文")
    void logsDoNotContainCode() {
        Logger logger = (Logger) LoggerFactory.getLogger(DevMailbox.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            mailbox.send("someone@example.com", "482913");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
                .isNotEmpty()
                .allSatisfy(
                        event -> assertThat(event.getFormattedMessage()).doesNotContain("482913"));
    }

    private static String sixDigits(int value) {
        return String.format("%06d", value);
    }
}
