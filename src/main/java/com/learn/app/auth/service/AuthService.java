package com.learn.app.auth.service;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.dto.AuthUserResponse;
import com.learn.app.auth.security.AccessTokenClaims;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.LoginAttempt;
import com.learn.app.auth.store.LoginAttemptStore;
import com.learn.app.auth.store.RefreshTokenRecord;
import com.learn.app.auth.store.RefreshTokenStore;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.common.FieldViolation;
import com.learn.app.common.FieldViolationPayload;
import com.learn.app.config.SnowflakeIdGenerator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 注册与登录的业务口径。
 *
 * <p>三条硬约束：邮箱先归一后判定唯一性；注册一律沉默且不签发会话；登录按「参数 → 锁定 → 凭证 → 状态」 的固定顺序判定。
 */
@Service
public class AuthService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final int EMAIL_MAX_LENGTH = 254;
    private static final int MAX_RETRY_AFTER_SECONDS = 900;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 用户对象里的时间口径：UTC、ISO-8601、毫秒精度、以 {@code Z} 结尾。 */
    private static final DateTimeFormatter CREATED_AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final UserStore users;
    private final LoginAttemptStore attempts;
    private final RefreshTokenStore refreshTokens;
    private final PasswordService passwords;
    private final TokenService tokens;
    private final AuthProperties properties;
    private final Clock clock;
    private final SnowflakeIdGenerator idGenerator;

    /** 一次成功认证换来的两枚令牌原文；只写进 cookie，从不回显。 */
    public record IssuedTokens(String accessToken, String refreshToken) {}

    public AuthService(
            UserStore users,
            LoginAttemptStore attempts,
            RefreshTokenStore refreshTokens,
            PasswordService passwords,
            TokenService tokens,
            AuthProperties properties,
            Clock clock,
            SnowflakeIdGenerator idGenerator) {
        this.users = users;
        this.attempts = attempts;
        this.refreshTokens = refreshTokens;
        this.passwords = passwords;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
        this.idGenerator = idGenerator;
    }

    /**
     * 注册。无论邮箱是否已被使用，调用方都得到同一个成功响应。
     *
     * <p>已激活与已注销的邮箱一律不动；只有「未验证且超过宽限期」的账号会被同位换新， 换新是一次原子替换，并发注册不会建出两个账号。
     */
    public void register(String rawEmail, String rawPassword) {
        String email = validatedEmail(rawEmail);
        Instant now = clock.instant();
        // 每条合法路径都先做一次同成本的慢哈希：新邮箱的结果真正落库，已存在邮箱的结果被丢弃。
        // 否则「已注册」分支省掉这次哈希，注册接口就能按耗时枚举邮箱是否已存在。
        String passwordHash = passwords.hash(rawPassword);

        Optional<AuthUser> existing = users.findByEmail(email);
        if (existing.isEmpty()) {
            users.createIfAbsent(newUser(email, passwordHash, now));
            return;
        }

        AuthUser user = existing.get();
        if (user.status() != UserStatus.EMAIL_UNVERIFIED) {
            return;
        }
        if (!user.createdAt().plus(properties.unverifiedGrace()).isBefore(now)) {
            return;
        }
        users.replaceIf(user, newUser(email, passwordHash, now));
    }

    /** 登录。失败路径的响应与耗时必须与「账号不存在」不可区分。 */
    public IssuedTokens login(String rawEmail, String rawPassword) {
        String email = validatedEmail(rawEmail);
        Instant now = clock.instant();

        LoginAttempt attempt = attempts.snapshot(email);
        if (attempt.lockedAt(now)) {
            throw locked(attempt.lockedUntil(), now);
        }

        Optional<AuthUser> found = users.findByEmail(email);
        if (found.isEmpty() || found.get().status() == UserStatus.DELETED) {
            passwords.verifyDummy(rawPassword);
            attempts.recordFailure(email);
            throw invalidCredentials();
        }

        AuthUser user = found.get();
        if (!passwords.matches(rawPassword, user.passwordHash())) {
            attempts.recordFailure(email);
            throw invalidCredentials();
        }

        if (user.status() == UserStatus.EMAIL_UNVERIFIED) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "请先完成邮箱验证");
        }
        if (user.status() == UserStatus.LOCKED) {
            Instant lockedUntil =
                    attempt.lockedUntil() == null
                            ? now.plus(properties.lockDuration())
                            : attempt.lockedUntil();
            throw locked(lockedUntil, now);
        }

        attempts.reset(email);
        return issueTokens(user, now);
    }

    /**
     * 续期。成功时换发两枚新令牌，旧 refresh 立即失效；失败一律按 401 处理，调用方无法区分原因。
     *
     * <p>提交一枚已作废的 refresh 视为重放：连同该轮换链上仍有效的令牌一起撤销。
     */
    public IssuedTokens refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw invalidSession();
        }
        Instant now = clock.instant();
        String currentHash = sha256(rawRefreshToken);
        RefreshTokenRecord current =
                refreshTokens.findByHash(currentHash).orElseThrow(AuthService::invalidSession);

        Optional<AuthUser> owner = users.findById(current.userId());
        if (owner.isEmpty() || owner.get().status() == UserStatus.DELETED) {
            refreshTokens.revokeFamily(current.familyId(), now);
            throw invalidSession();
        }

        String successorRaw = randomToken();
        RefreshTokenRecord successor =
                new RefreshTokenRecord(
                        sha256(successorRaw),
                        current.userId(),
                        current.familyId(),
                        now,
                        now.plus(properties.refreshTtl()),
                        null,
                        null);
        // 作废旧令牌、写入后继、以及重放时的整链撤销都在同一次原子轮换里完成。
        RefreshTokenRecord rotated =
                refreshTokens
                        .rotate(currentHash, successor, now)
                        .orElseThrow(AuthService::invalidSession);
        return new IssuedTokens(tokens.issue(rotated.userId()), successorRaw);
    }

    /**
     * 登出。任意凭证状态都不拒绝：空或未知 refresh 静默返回，有效 refresh 则撤销其所属轮换链。
     *
     * <p>不校验账号状态：锁定、未验证与已注销的会话同样必须能退出，否则用户会被困在登录态。
     */
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens
                .findByHash(sha256(rawRefreshToken))
                .ifPresent(
                        record -> refreshTokens.revokeFamily(record.familyId(), clock.instant()));
    }

    /**
     * 当前用户。状态每次按 {@code sub} 从存储读取，token 载荷不参与状态判定。
     *
     * <p>凭证无效与账号已注销都收敛为同一个 401；离开 {@code active} 的账号按状态返回 403 或 423。
     */
    public AuthUserResponse currentUser(String accessToken) {
        AccessTokenClaims claims =
                tokens.verify(accessToken).orElseThrow(AuthService::invalidSession);
        Instant now = clock.instant();
        AuthUser user =
                users.findById(claims.subject())
                        .filter(found -> found.status() != UserStatus.DELETED)
                        .orElseThrow(AuthService::invalidSession);
        // iat 只有秒精度，改密时刻带毫秒：按「iat 早于改密时刻即无效」的字面口径比较。
        // 同一秒内签发的 token 无法区分先后，按无效处理（失败关闭）。
        if (claims.issuedAt().isBefore(user.passwordChangedAt())) {
            throw invalidSession();
        }
        if (user.status() == UserStatus.EMAIL_UNVERIFIED) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "请先完成邮箱验证");
        }
        if (user.status() == UserStatus.LOCKED) {
            throw locked(now.plus(properties.lockDuration()), now);
        }
        return new AuthUserResponse(
                user.id(),
                user.email(),
                user.nickname(),
                user.status().name().toLowerCase(Locale.ROOT),
                CREATED_AT_FORMAT.format(user.createdAt()));
    }

    /** 归一：去首尾空白并转小写；格式与长度都按归一后的值判定。 */
    private static String validatedEmail(String rawEmail) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty()) {
            throw fieldError("email", "请输入邮箱");
        }
        if (email.length() > EMAIL_MAX_LENGTH) {
            throw fieldError("email", "邮箱长度不能超过 254 个字符");
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw fieldError("email", "邮箱格式不正确");
        }
        return email;
    }

    private static BusinessException fieldError(String field, String message) {
        return new BusinessException(
                ErrorCode.INVALID_PARAM,
                "参数校验失败",
                new FieldViolationPayload(List.of(new FieldViolation(field, message))));
    }

    private static BusinessException invalidCredentials() {
        return new BusinessException(ErrorCode.UNAUTHORIZED, "邮箱或密码不正确");
    }

    private static BusinessException invalidSession() {
        return new BusinessException(ErrorCode.UNAUTHORIZED);
    }

    private static BusinessException locked(Instant lockedUntil, Instant now) {
        long seconds = (long) Math.ceil(Duration.between(now, lockedUntil).toMillis() / 1000.0);
        int clamped = (int) Math.min(MAX_RETRY_AFTER_SECONDS, Math.max(1, seconds));
        return new BusinessException(
                ErrorCode.LOCKED, ErrorCode.LOCKED.message(), new RetryAfterPayload(clamped));
    }

    private IssuedTokens issueTokens(AuthUser user, Instant now) {
        String rawRefresh = randomToken();
        refreshTokens.store(
                new RefreshTokenRecord(
                        sha256(rawRefresh),
                        user.id(),
                        UUID.randomUUID().toString(),
                        now,
                        now.plus(properties.refreshTtl()),
                        null,
                        null));
        return new IssuedTokens(tokens.issue(user.id()), rawRefresh);
    }

    private AuthUser newUser(String email, String passwordHash, Instant now) {
        return new AuthUser(
                String.valueOf(idGenerator.nextId()),
                email,
                passwordHash,
                null,
                UserStatus.EMAIL_UNVERIFIED,
                now,
                now,
                null);
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前 JVM 不提供 SHA-256", exception);
        }
    }
}
