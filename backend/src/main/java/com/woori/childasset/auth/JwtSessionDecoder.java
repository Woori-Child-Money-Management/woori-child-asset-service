package com.woori.childasset.auth;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

public final class JwtSessionDecoder implements JwtDecoder {
    private final JwtDecoder signatures;
    private final JdbcClient jdbc;
    private final Clock clock;

    public JwtSessionDecoder(JwtDecoder signatures, JdbcClient jdbc, Clock clock) {
        this.signatures = signatures;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Jwt decode(String token) throws JwtException {
        Jwt jwt = signatures.decode(token);
        var now = clock.instant();
        var issuedAt = jwt.getIssuedAt();
        var expiresAt = jwt.getExpiresAt();
        var audience = jwt.getAudience();
        if (!AuthService.ISSUER.equals(jwt.getClaimAsString("iss"))
                || audience == null || !audience.contains(AuthService.AUDIENCE)
                || issuedAt == null || issuedAt.isAfter(now) || expiresAt == null
                || !expiresAt.isAfter(now) || !expiresAt.isAfter(issuedAt)
                || (jwt.getNotBefore() != null && jwt.getNotBefore().isAfter(now))) {
            throw new BadJwtException("Invalid access token claims.");
        }

        UUID userId = uuid(jwt.getSubject());
        UUID sessionId = uuid(jwt.getClaimAsString("sid"));
        try {
            var session = jdbc.sql("""
                    SELECT id FROM auth_sessions
                    WHERE id = :sessionId AND user_id = :userId AND revoked_at IS NULL AND expires_at > :now
                    """)
                    .param("sessionId", sessionId.toString())
                    .param("userId", userId.toString())
                    .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                    .query(String.class).optional();
            if (session.isEmpty()) {
                throw new BadJwtException("Invalid authentication session.");
            }
        } catch (DataAccessException e) {
            throw new JwtException("Could not load authentication session.", e);
        }
        return jwt;
    }

    private static UUID uuid(String value) {
        try {
            UUID parsed = UUID.fromString(value);
            if (parsed.toString().equalsIgnoreCase(value)) {
                return parsed;
            }
        } catch (IllegalArgumentException | NullPointerException invalid) {
            // Report malformed or missing UUID claims uniformly.
        }
        throw new BadJwtException("Invalid access token identifier.");
    }
}
