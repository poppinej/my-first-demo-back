package com.learn.app.auth.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.learn.app.auth.VerificationProperties;
import com.learn.app.auth.mail.VerificationMailSender;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryUserStore;
import com.learn.app.auth.store.InMemoryVerificationCodeStore;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.auth.store.VerificationCodeRecord;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.support.AuthUserFixtures;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-email-verification：签发的码只发邮件、限时限次、失败同形、重发沉默。 */
class VerificationServiceTest {

    private static final Instant START = Instant.parse("2026-12-07T00:00:00Z");
    private static final String EMAIL = "user@example.com";

    private final MutableClock clock = new MutableClock(START);
    private final VerificationProperties properties =
            new VerificationProperties(Duration.ofMinutes(15), Duration.ofSeconds(60), 5, 50);
    private final InMemoryUserStore users = new InMemoryUserStore();
    private final InMemoryVerificationCodeStore codes = new InMemoryVerificationCodeStore();
    private final PasswordService passwords = new PasswordService();
    private final RecordingMailSender mail = new RecordingMailSender();
    private VerificationService service;

    @BeforeEach
    void setUp() {
        service = new VerificationService(users, codes, passwords, mail, properties, clock);
    }

    @Test
    @DisplayName("签发的码是 6 位数字，存储里只有哈希")
    void issuesSixDigitCodeAndStoresOnlyHash() {
        seedUnverified(EMAIL);

        service.issueIfEligible(EMAIL);

        assertThat(mail.sent()).hasSize(1);
        String code = mail.lastCode();
        assertThat(code).matches("\\d{6}");
        assertThat(mail.sent().get(0).email()).isEqualTo(EMAIL);

        VerificationCodeRecord record = codes.snapshot(EMAIL).orElseThrow();
        assertThat(record.codeHash()).isNotEqualTo(code);
        assertThat(passwords.matches(code, record.codeHash())).isTrue();
        assertThat(record.expiresAt()).isEqualTo(START.plus(Duration.ofMinutes(15)));
        assertThat(record.attemptsUsed()).isZero();
    }

    @Test
    @DisplayName("超过 15 分钟后正确码也失败")
    void rejectsCodeAfterExpiry() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        clock.advance(Duration.ofMinutes(15));

        assertThatThrownBy(() -> service.confirm(EMAIL, code))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("重新签发后旧码立即失效")
    void issuingNewCodeInvalidatesPrevious() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String first = mail.lastCode();

        clock.advance(Duration.ofSeconds(61));
        service.issueIfEligible(EMAIL);
        String second = mail.lastCode();

        assertThatThrownBy(() -> service.confirm(EMAIL, first))
                .isInstanceOf(BusinessException.class);
        service.confirm(EMAIL, second);
        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("前 4 次错误后第 5 次正确仍通过")
    void fourthMistakeStillAllowsCorrectCode() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> service.confirm(EMAIL, wrongCode(code)))
                    .isInstanceOf(BusinessException.class);
        }

        service.confirm(EMAIL, code);
        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("第 5 次错误后码被作废，正确码也失败")
    void fifthMistakeInvalidatesCode() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.confirm(EMAIL, wrongCode(code)))
                    .isInstanceOf(BusinessException.class);
        }

        assertThat(codes.snapshot(EMAIL)).isEmpty();
        assertThatThrownBy(() -> service.confirm(EMAIL, code))
                .isInstanceOf(BusinessException.class);
        assertThat(users.findByEmail(EMAIL).orElseThrow().status())
                .isEqualTo(UserStatus.EMAIL_UNVERIFIED);
    }

    @Test
    @DisplayName("签发与确认都按 trim + 小写归一邮箱")
    void normalizesEmailOnIssueAndConfirm() {
        seedUnverified(EMAIL);

        service.issueIfEligible("  User@Example.com ");
        assertThat(mail.sent().get(0).email()).isEqualTo(EMAIL);

        service.confirm(" USER@example.COM ", mail.lastCode());
        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("未知、已注销、过期、已作废、错误码五类失败同形")
    void failureModesShareOneResponse() {
        users.save(AuthUserFixtures.deleted("9", "gone@example.com", passwords.hash("x"), START));
        BusinessException unknown = failure("ghost@example.com", "123456");
        BusinessException deleted = failure("gone@example.com", "123456");

        seedUnverified("expired@example.com");
        service.issueIfEligible("expired@example.com");
        clock.advance(Duration.ofMinutes(15));
        BusinessException expired = failure("expired@example.com", "123456");

        seedUnverified("burned@example.com");
        service.issueIfEligible("burned@example.com");
        for (int i = 0; i < 5; i++) {
            failure("burned@example.com", "123456");
        }
        BusinessException burned = failure("burned@example.com", "123456");

        seedUnverified("typo@example.com");
        service.issueIfEligible("typo@example.com");
        BusinessException mismatch = failure("typo@example.com", wrongCode(mail.lastCode()));

        List<BusinessException> failures = List.of(unknown, deleted, expired, burned, mismatch);
        assertThat(failures)
                .allSatisfy(
                        error -> {
                            assertThat(error.errorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                            assertThat(error.data()).isNull();
                            assertThat(error.getMessage()).isNotBlank();
                        });
        assertThat(failures.stream().map(Throwable::getMessage).distinct()).hasSize(1);
    }

    @Test
    @DisplayName("成功确认后账号变 active，同一枚码不能再用")
    void confirmActivatesAccountExactlyOnce() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        service.confirm(EMAIL, code);

        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
        assertThatThrownBy(() -> service.confirm(EMAIL, code))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("已激活、已注销、未注册邮箱都不签发，但都做一次等价慢哈希")
    void issueSkipsAccountsThatAreNotUnverified() {
        CountingPasswordService counting = new CountingPasswordService();
        VerificationService verifying =
                new VerificationService(users, codes, counting, mail, properties, clock);
        users.save(AuthUserFixtures.active("8", "ready@example.com", counting.hash("x"), START));
        users.save(AuthUserFixtures.deleted("9", "gone@example.com", counting.hash("x"), START));

        verifying.issueIfEligible("ready@example.com");
        verifying.issueIfEligible("gone@example.com");
        verifying.issueIfEligible("ghost@example.com");

        assertThat(mail.sent()).isEmpty();
        assertThat(codes.snapshot("ready@example.com")).isEmpty();
        // 注册接口不能按耗时区分邮箱状态：三条不签发路径各验一次虚位哈希。
        assertThat(counting.dummyCalls()).isEqualTo(3);

        seedUnverified("fresh@example.com");
        verifying.issueIfEligible("fresh@example.com");

        assertThat(mail.sent()).hasSize(1);
        assertThat(counting.dummyCalls()).isEqualTo(3);
    }

    @Test
    @DisplayName("确认读取后账号被重新注册重建时，不覆盖新账号")
    void confirmDoesNotOverwriteAccountRebuiltAfterRead() {
        AuthUser original =
                AuthUserFixtures.unverified("1", EMAIL, passwords.hash("old-password"), START);
        users.save(original);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        AuthUser rebuilt =
                AuthUserFixtures.unverified("2", EMAIL, passwords.hash("new-password"), START);
        assertThat(users.replaceIf(original, rebuilt)).isTrue();

        // 模拟确认请求已经读到旧快照之后账号才被重建：此时旧码仍留在槽位里。
        VerificationService staleReader =
                new VerificationService(
                        new StaleFirstReadUserStore(users, original),
                        codes,
                        passwords,
                        mail,
                        properties,
                        clock);

        assertThatThrownBy(() -> staleReader.confirm(EMAIL, code))
                .isInstanceOf(BusinessException.class);

        AuthUser current = users.findByEmail(EMAIL).orElseThrow();
        assertThat(current.id()).isEqualTo("2");
        assertThat(current.status()).isEqualTo(UserStatus.EMAIL_UNVERIFIED);
        assertThat(passwords.matches("new-password", current.passwordHash())).isTrue();
    }

    @Test
    @DisplayName("冷却期内重发不换码，旧码仍可确认")
    void resendWithinCooldownKeepsCurrentCode() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        clock.advance(Duration.ofSeconds(30));
        service.resend(EMAIL);

        assertThat(mail.sent()).hasSize(1);
        service.confirm(EMAIL, code);
        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("满 60 秒后重发换新码，旧码失效")
    void resendAfterCooldownReplacesCode() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String first = mail.lastCode();

        clock.advance(Duration.ofSeconds(60));
        service.resend(EMAIL);

        assertThat(mail.sent()).hasSize(2);
        assertThatThrownBy(() -> service.confirm(EMAIL, first))
                .isInstanceOf(BusinessException.class);
        service.confirm(EMAIL, mail.lastCode());
        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("码被作废后，冷却期内重发仍不新增邮件")
    void resendStaysSilentWhileCoolingEvenAfterCodeInvalidated() {
        seedUnverified(EMAIL);
        service.issueIfEligible(EMAIL);
        String code = mail.lastCode();

        for (int i = 0; i < 5; i++) {
            failure(EMAIL, wrongCode(code));
        }
        clock.advance(Duration.ofSeconds(30));

        service.resend(EMAIL);
        assertThat(mail.sent()).hasSize(1);

        clock.advance(Duration.ofSeconds(30));
        service.resend(EMAIL);
        assertThat(mail.sent()).hasSize(2);
    }

    private void seedUnverified(String email) {
        AuthUser user =
                AuthUserFixtures.unverified(
                        String.valueOf(email.hashCode()),
                        email,
                        passwords.hash("password123"),
                        START);
        users.save(user);
    }

    /** 与真实码不同的 6 位数字，避免撞码导致用例偶发通过。 */
    private static String wrongCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private BusinessException failure(String email, String code) {
        return catchThrowableOfType(() -> service.confirm(email, code), BusinessException.class);
    }

    /** 记录发出的邮件；验证码原文只能从这里读到（真实实现只进 dev 发件箱）。 */
    private static final class RecordingMailSender implements VerificationMailSender {

        private final List<Sent> messages = new ArrayList<>();

        @Override
        public void send(String email, String code) {
            messages.add(new Sent(email, code));
        }

        List<Sent> sent() {
            return messages;
        }

        String lastCode() {
            return messages.get(messages.size() - 1).code();
        }
    }

    private record Sent(String email, String code) {}

    /** 统计虚位哈希次数：注册接口不得用耗时泄露邮箱状态。 */
    private static final class CountingPasswordService extends PasswordService {

        private int dummyCalls;

        @Override
        public boolean verifyDummy(String rawPassword) {
            dummyCalls++;
            return super.verifyDummy(rawPassword);
        }

        int dummyCalls() {
            return dummyCalls;
        }
    }

    /** 首次 {@code findByEmail} 返回旧快照，之后委托真实存储：复现「读取后被重建」的交错。 */
    private static final class StaleFirstReadUserStore implements UserStore {

        private final UserStore delegate;
        private final AuthUser stale;
        private boolean served;

        StaleFirstReadUserStore(UserStore delegate, AuthUser stale) {
            this.delegate = delegate;
            this.stale = stale;
        }

        @Override
        public Optional<AuthUser> findByEmail(String normalizedEmail) {
            if (!served) {
                served = true;
                return Optional.of(stale);
            }
            return delegate.findByEmail(normalizedEmail);
        }

        @Override
        public Optional<AuthUser> findById(String id) {
            return delegate.findById(id);
        }

        @Override
        public Optional<AuthUser> createIfAbsent(AuthUser candidate) {
            return delegate.createIfAbsent(candidate);
        }

        @Override
        public boolean replaceIf(AuthUser expected, AuthUser replacement) {
            return delegate.replaceIf(expected, replacement);
        }

        @Override
        public void save(AuthUser user) {
            delegate.save(user);
        }
    }
}
