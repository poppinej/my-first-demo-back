package com.learn.app.auth.mail;

import com.learn.app.auth.VerificationProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * dev 专用的内存发件箱。
 *
 * <p>邮件正文是验证码明文在本进程内唯一的落地处：日志只记收件邮箱，不记码。容量按配置丢弃最旧的邮件， 读取按发送时间倒序。进程重启即清空。
 */
@Component
@Profile("dev")
public class DevMailbox implements VerificationMailSender {

    private static final Logger log = LoggerFactory.getLogger(DevMailbox.class);
    private static final String SUBJECT = "【WanderChina】邮箱验证码";

    /** 一封已发出的邮件；{@code body} 含验证码明文。 */
    public record MailMessage(String to, String subject, String body, Instant sentAt) {}

    private final Clock clock;
    private final int capacity;
    private final long ttlMinutes;
    private final Deque<MailMessage> messages = new ArrayDeque<>();

    public DevMailbox(Clock clock, VerificationProperties properties) {
        this.clock = clock;
        this.capacity = properties.mailboxCapacity();
        this.ttlMinutes = properties.codeTtl().toMinutes();
    }

    @Override
    public synchronized void send(String email, String code) {
        messages.addFirst(
                new MailMessage(
                        email,
                        SUBJECT,
                        "你的邮箱验证码是 %s，%d 分钟内有效。".formatted(code, ttlMinutes),
                        clock.instant()));
        while (messages.size() > capacity) {
            messages.removeLast();
        }
        log.info("验证码邮件已存入 dev 发件箱：{}", email);
    }

    /** 快照：最新的在前。 */
    public synchronized List<MailMessage> messages() {
        return List.copyOf(messages);
    }
}
