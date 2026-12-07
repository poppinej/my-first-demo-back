package com.learn.app.auth.verification;

import com.learn.app.auth.VerificationProperties;
import com.learn.app.auth.mail.VerificationMailSender;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.auth.store.VerificationCodeRecord;
import com.learn.app.auth.store.VerificationCodeStore;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 邮箱验证码的签发、重发与确认。
 *
 * <p>三条硬约束：明文只交给 {@link VerificationMailSender}，服务端只存 PBKDF2 哈希；所有确认失败收敛成同一个 {@code
 * BusinessException(40000)}，调用方无法区分原因；重发对任何邮箱状态都沉默成功，冷却期内什么都不做。
 */
@Service
public class VerificationService {

    private static final Pattern CODE_PATTERN = Pattern.compile("\\d{6}");
    private static final String INVALID_CODE_MESSAGE = "验证码不正确或已过期";
    private static final int CODE_BOUND = 1_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserStore users;
    private final VerificationCodeStore codes;
    private final PasswordService passwords;
    private final VerificationMailSender mail;
    private final VerificationProperties properties;
    private final Clock clock;

    public VerificationService(
            UserStore users,
            VerificationCodeStore codes,
            PasswordService passwords,
            VerificationMailSender mail,
            VerificationProperties properties,
            Clock clock) {
        this.users = users;
        this.codes = codes;
        this.passwords = passwords;
        this.mail = mail;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 注册后调用：只给 {@code email_unverified} 账号签发票。其余状态（含已注销与不存在）静默返回，
     * 与注册响应本身的沉默口径一致；不签发的分支同样执行一次等价慢哈希，避免注册接口按耗时枚举邮箱状态。
     */
    public void issueIfEligible(String rawEmail) {
        String email = normalize(rawEmail);
        users.findByEmail(email)
                .filter(user -> user.status() == UserStatus.EMAIL_UNVERIFIED)
                .ifPresentOrElse(
                        user -> issue(user, clock.instant()),
                        () -> passwords.verifyDummy("000000"));
    }

    /**
     * 重发：对未知、已注销、已激活与未验证邮箱一律沉默。
     *
     * <p>「检查冷却 +
     * 签发」在存储层一次原子完成：并发重发最多只有一次真正发信。冷却期内不签发、不作废旧码，也不能借此推断这个邮箱是否刚收到过码；码被作废或消费后冷却仍然有效，因为最近签发时刻独立于槽位保存。
     */
    public void resend(String rawEmail) {
        String email = normalize(rawEmail);
        Optional<AuthUser> found =
                users.findByEmail(email)
                        .filter(user -> user.status() == UserStatus.EMAIL_UNVERIFIED);
        if (found.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        String code = newCode();
        if (codes.issueIfCooldownElapsed(record(email, code, now), properties.resendCooldown())) {
            mail.send(email, code);
        }
    }

    /**
     * 确认：码正确且未过期时把账号置为 {@code active} 并作废该码。
     *
     * <p>未知邮箱、已注销、已激活、过期、已作废与错误码全部收敛成同一个失败；每条失败路径都做一次等价 慢哈希，避免用耗时反推邮箱或码的状态。
     */
    public void confirm(String rawEmail, String rawCode) {
        String email = normalize(rawEmail);
        String code = rawCode == null ? "" : rawCode.trim();
        Instant now = clock.instant();

        Optional<AuthUser> found =
                users.findByEmail(email)
                        .filter(user -> user.status() == UserStatus.EMAIL_UNVERIFIED);
        if (!CODE_PATTERN.matcher(code).matches() || found.isEmpty()) {
            passwords.verifyDummy(code);
            throw invalidCode();
        }

        Optional<VerificationCodeRecord> slot = codes.snapshot(email);
        if (slot.isEmpty()) {
            passwords.verifyDummy(code);
            throw invalidCode();
        }

        VerificationCodeRecord record = slot.get();
        if (record.expiredAt(now)) {
            // 过期槽位顺手清掉，否则它会一直占着内存直到下次签发覆盖。
            codes.consume(email, record);
            passwords.verifyDummy(code);
            throw invalidCode();
        }
        if (!passwords.matches(code, record.codeHash())) {
            codes.recordFailure(email, record, properties.maxAttempts());
            throw invalidCode();
        }
        if (!codes.consume(email, record)) {
            // 并发下另一请求已确认同一枚码：本次同样按失败处理，激活只发生一次。
            throw invalidCode();
        }
        // 条件写回：读取快照之后账号可能已被超期重新注册整条重建（新 id、新密码）。
        // 无条件 save 会把新账号覆盖回旧快照，因此只有当前仍是同一账号时才激活。
        if (!users.replaceIf(found.get(), found.get().withStatus(UserStatus.ACTIVE, now))) {
            throw invalidCode();
        }
    }

    /** 签发只做两件事：整条替换码槽位、把明文交给邮件通道。 */
    private void issue(AuthUser user, Instant now) {
        String code = newCode();
        codes.issue(record(user.email(), code, now));
        mail.send(user.email(), code);
    }

    /** 生成一枚新码及其待确认记录；慢哈希在存储锁外完成。 */
    private VerificationCodeRecord record(String email, String code, Instant now) {
        return new VerificationCodeRecord(
                email, passwords.hash(code), now.plus(properties.codeTtl()), 0, now);
    }

    private static String newCode() {
        return String.format(Locale.ROOT, "%06d", RANDOM.nextInt(CODE_BOUND));
    }

    /** 归一：去首尾空白并转小写；确认与重发都不因格式问题给出不同的失败。 */
    private static String normalize(String rawEmail) {
        return rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private static BusinessException invalidCode() {
        return new BusinessException(ErrorCode.INVALID_PARAM, INVALID_CODE_MESSAGE);
    }
}
