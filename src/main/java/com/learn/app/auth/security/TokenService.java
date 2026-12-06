package com.learn.app.auth.security;

import com.learn.app.auth.AuthProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** HS256 access token 的签发与校验：算法头显式限定，载荷只放 sub/iat/exp。 */
@Component
public class TokenService {

    private static final JWSAlgorithm ALGORITHM = JWSAlgorithm.HS256;

    private final JWSSigner signer;
    private final JWSVerifier verifier;
    private final AuthProperties properties;
    private final Clock clock;

    public TokenService(AuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        byte[] secret = properties.jwtSecret().getBytes(StandardCharsets.UTF_8);
        try {
            this.signer = new MACSigner(secret);
            this.verifier = new MACVerifier(secret);
        } catch (JOSEException exception) {
            throw new IllegalStateException("JWT 签名密钥不可用", exception);
        }
    }

    public String issue(String subject) {
        Instant issuedAt = clock.instant();
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .subject(subject)
                        .issueTime(Date.from(issuedAt))
                        .expirationTime(Date.from(issuedAt.plus(properties.accessTtl())))
                        .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(ALGORITHM), claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException exception) {
            throw new IllegalStateException("签发 access token 失败", exception);
        }
        return jwt.serialize();
    }

    /** 校验失败一律返回空，调用方不需要区分失败原因。 */
    public Optional<AccessTokenClaims> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!ALGORITHM.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verifier)) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Instant issuedAt = toInstant(claims.getIssueTime());
            Instant expiresAt = toInstant(claims.getExpirationTime());
            String subject = claims.getSubject();
            if (issuedAt == null || expiresAt == null || subject == null || subject.isBlank()) {
                return Optional.empty();
            }
            if (!expiresAt.isAfter(clock.instant())) {
                return Optional.empty();
            }
            return Optional.of(new AccessTokenClaims(subject, issuedAt, expiresAt));
        } catch (ParseException | JOSEException exception) {
            return Optional.empty();
        }
    }

    private static Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }
}
