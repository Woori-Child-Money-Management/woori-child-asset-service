package com.woori.childasset.planreview.notification;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationDevices implements FcmPushSender.Devices {
    /** BE1이 가족 소속과 결과 공유 권한을 확인해 현재 수신 가능한 보호자 ID만 반환한다. */
    public interface Recipients {
        Set<UUID> eligibleGuardians(UUID family, String scopeKey);
    }

    public record Registered(UUID deviceId, Instant registeredAt) {}
    private final JdbcTemplate db;
    private final PushTokenCipher cipher;
    private final ObjectProvider<Recipients> recipients;

    NotificationDevices(JdbcTemplate db, PushTokenCipher cipher, ObjectProvider<Recipients> recipients) {
        this.db = db;
        this.cipher = cipher;
        this.recipients = recipients;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Transactional
    public Registered register(UUID user, UUID deviceId, String token, String platform) {
        if (token == null || token.isBlank() || platform == null || platform.isBlank() || platform.length() > 32)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        byte[] bytes = token.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > PushTokenCipher.MAX_TOKEN_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String digest = hash(bytes);
        byte[] encrypted = cipher.encrypt(bytes);
        String id = deviceId.toString();
        db.update("""
                INSERT INTO notification_devices(id,user_id,token_hash,encrypted_token,platform,registered_at)
                VALUES(?,?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=notification_devices.id
                """, id, user.toString(), digest, encrypted, platform);
        var owners = db.queryForList("SELECT user_id FROM notification_devices WHERE id=? FOR UPDATE", String.class, id);
        if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (!owners.getFirst().equals(user.toString())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        try {
            db.update("""
                    UPDATE notification_devices SET token_hash=?,encrypted_token=?,platform=?,registered_at=UTC_TIMESTAMP(6),
                        disabled_at=NULL WHERE id=? AND (token_hash<>? OR BINARY platform<>BINARY ? OR disabled_at IS NOT NULL)
                    """, digest, encrypted, platform, id, digest, platform);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return db.queryForObject("SELECT registered_at FROM notification_devices WHERE id=?",
                (rs, row) -> new Registered(deviceId, rs.getObject(1, java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC)), id);
    }

    @Transactional
    public void disable(UUID user, UUID device) {
        var owners = db.queryForList("SELECT user_id FROM notification_devices WHERE id=? FOR UPDATE",
                String.class, device.toString());
        if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!owners.getFirst().equals(user.toString())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        db.update("UPDATE notification_devices SET disabled_at=UTC_TIMESTAMP(6) WHERE id=? AND disabled_at IS NULL",
                device.toString());
    }

    @Override
    public Optional<UUID> recipient(UUID family, String scopeKey) {
        Recipients access = recipients.getIfAvailable();
        if (access == null) return Optional.empty();
        var guardians = access.eligibleGuardians(family, scopeKey);
        if (guardians.isEmpty()) return Optional.empty();
        return new NamedParameterJdbcTemplate(db).queryForList("""
                SELECT id FROM notification_devices WHERE user_id IN (:owners) AND disabled_at IS NULL
                ORDER BY registered_at DESC,id LIMIT 1
                """, Map.of("owners", guardians.stream().map(UUID::toString).toList()), String.class)
                .stream().findFirst().map(UUID::fromString);
    }

    @Override
    public Optional<String> authorizedToken(UUID event, UUID device) {
        Recipients access = recipients.getIfAvailable();
        if (access == null) return Optional.empty();
        return db.query("""
                SELECT e.family_id,e.scope_key,d.user_id,d.encrypted_token FROM push_deliveries p
                JOIN review_events e ON e.id=p.event_id JOIN notification_devices d ON d.id=p.device_id
                WHERE p.event_id=? AND d.id=? AND d.disabled_at IS NULL
                """, (rs, row) -> {
                    var guardians = access.eligibleGuardians(UUID.fromString(rs.getString(1)),rs.getString(2));
                    if (!guardians.contains(UUID.fromString(rs.getString(3)))) return Optional.<String>empty();
                    return Optional.of(new String(cipher.decrypt(rs.getBytes(4)), StandardCharsets.UTF_8));
                }, event.toString(), device.toString()).stream().findFirst().flatMap(value -> value);
    }
}
