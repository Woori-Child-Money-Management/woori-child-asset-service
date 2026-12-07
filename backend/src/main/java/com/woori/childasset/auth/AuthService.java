package com.woori.childasset.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtEncodingException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "auth.enabled", havingValue = "true")
public class AuthService {
    static final String ISSUER = "child-asset-service";
    static final String AUDIENCE = "child-asset-api";
    private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    private static final Duration SESSION_TTL = Duration.ofDays(7);
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwtEncoder;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final String dummyPasswordHash;

    AuthService(JdbcClient jdbc, PasswordEncoder passwords, JwtEncoder jwtEncoder, Clock clock) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.jwtEncoder = jwtEncoder;
        this.clock = clock;
        dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public TokenResult login(String email, String password, String previousRefreshToken) {
        String normalizedEmail = normalize(email);
        if (password == null || password.isEmpty() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        var account = jdbc.sql("""
                SELECT id, password_hash FROM users WHERE email = :email AND status = 'ACTIVE'
                """)
                .param("email", normalizedEmail)
                .query((row, index) -> new Account(UUID.fromString(row.getString("id")), row.getString("password_hash")))
                .optional();
        String hash = account.map(Account::passwordHash).orElse(null);
        if (!passwords.matches(password, hash == null ? dummyPasswordHash : hash) || hash == null) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }

        UUID userId = account.orElseThrow().id();
        UUID sessionId = UUID.randomUUID();
        Instant now = clock.instant();
        Instant sessionExpires = now.plus(SESSION_TTL);
        if (previousRefreshToken != null) {
            findSessionId(hashToken(previousRefreshToken)).ifPresent(id -> revokeSession(id, now));
        }
        jdbc.sql("""
                INSERT INTO auth_sessions (id, user_id, created_at, expires_at)
                VALUES (:id, :user, :now, :expires)
                """)
                .param("id", sessionId.toString())
                .param("user", userId.toString())
                .param("now", utc(now))
                .param("expires", utc(sessionExpires))
                .update();
        return issueTokens(userId, sessionId, now, sessionExpires, now.plus(ACCESS_TTL));
    }

    @Transactional
    public Optional<TokenResult> refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = hashToken(refreshToken);
        UUID sessionId = findSessionId(tokenHash).orElse(null);
        if (sessionId == null) {
            return Optional.empty();
        }

        // All token rotations for a session serialize on this row before reading the token.
        var lockedSession = jdbc.sql("""
                SELECT user_id, expires_at, revoked_at FROM auth_sessions WHERE id = :id FOR UPDATE
                """)
                .param("id", sessionId.toString())
                .query((row, index) -> new Session(UUID.fromString(row.getString("user_id")),
                        row.getObject("expires_at", LocalDateTime.class), row.getObject("revoked_at", LocalDateTime.class)))
                .optional();
        if (lockedSession.isEmpty()) {
            return Optional.empty();
        }
        var session = lockedSession.get();
        var lockedToken = jdbc.sql("""
                SELECT expires_at, used_at FROM refresh_tokens
                WHERE token_hash = :hash AND session_id = :session FOR UPDATE
                """)
                .param("hash", tokenHash)
                .param("session", sessionId.toString())
                .query((row, index) -> new StoredRefresh(
                        row.getObject("expires_at", LocalDateTime.class), row.getObject("used_at", LocalDateTime.class)))
                .optional();

        Instant now = clock.instant();
        if (session.revokedAt() != null || !session.expiresAt().isAfter(utc(now)) || lockedToken.isEmpty()) {
            return Optional.empty();
        }
        var token = lockedToken.get();
        if (!token.expiresAt().isAfter(utc(now))) {
            return Optional.empty();
        }
        if (token.usedAt() != null) {
            revokeSession(sessionId, now);
            // Return normally so session revocation commits before the controller responds with 401.
            return Optional.empty();
        }

        Instant sessionExpires = session.expiresAt().toInstant(ZoneOffset.UTC);
        Instant accessExpires = now.plus(ACCESS_TTL);
        if (sessionExpires.isBefore(accessExpires)) {
            accessExpires = sessionExpires;
        }
        if (!accessExpires.truncatedTo(ChronoUnit.SECONDS).isAfter(now)) {
            return Optional.empty();
        }
        jdbc.sql("UPDATE refresh_tokens SET used_at = :now WHERE token_hash = :hash")
                .param("now", utc(now)).param("hash", tokenHash).update();
        return Optional.of(issueTokens(session.userId(), sessionId, now, sessionExpires, accessExpires));
    }

    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        findSessionId(hashToken(refreshToken)).ifPresent(id -> revokeSession(id, clock.instant()));
    }

    private TokenResult issueTokens(UUID userId, UUID sessionId, Instant now, Instant sessionExpires, Instant accessExpires) {
        byte[] randomBytes = new byte[32];
        random.nextBytes(randomBytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        jdbc.sql("""
                INSERT INTO refresh_tokens (id, session_id, token_hash, issued_at, expires_at)
                VALUES (:id, :session, :hash, :now, :expires)
                """)
                .param("id", UUID.randomUUID().toString())
                .param("session", sessionId.toString())
                .param("hash", hashToken(refresh))
                .param("now", utc(now))
                .param("expires", utc(sessionExpires))
                .update();

        var claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .issuer(ISSUER)
                .audience(List.of(AUDIENCE))
                .claim("sid", sessionId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(accessExpires.truncatedTo(ChronoUnit.SECONDS))
                .build();
        var params = JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims);
        try {
            String access = jwtEncoder.encode(params).getTokenValue();
            return new TokenResult(
                    new AccessResponse(access, "Bearer", claims.getExpiresAt(), userId),
                    refresh, Duration.between(now, sessionExpires));
        } catch (JwtEncodingException e) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
    }

    private Optional<UUID> findSessionId(String tokenHash) {
        return jdbc.sql("SELECT session_id FROM refresh_tokens WHERE token_hash = :hash")
                .param("hash", tokenHash)
                .query(String.class).optional().map(UUID::fromString);
    }

    private void revokeSession(UUID sessionId, Instant now) {
        jdbc.sql("""
                UPDATE auth_sessions SET revoked_at = :now
                WHERE id = :id AND revoked_at IS NULL AND expires_at > :now
                """)
                .param("id", sessionId.toString())
                .param("now", utc(now))
                .update();
    }

    private static String normalize(String email) {
        String normalized = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !EMAIL.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        return normalized;
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record Account(UUID id, String passwordHash) {}

    record AccessResponse(String accessToken, String tokenType, Instant expiresAt, UUID guardianId) {}

    private record Session(UUID userId, LocalDateTime expiresAt, LocalDateTime revokedAt) {}

    private record StoredRefresh(LocalDateTime expiresAt, LocalDateTime usedAt) {}

    record TokenResult(AccessResponse access, String refreshToken, Duration refreshMaxAge) {}
}
