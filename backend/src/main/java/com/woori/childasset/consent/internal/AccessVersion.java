package com.woori.childasset.consent.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;

import com.woori.childasset.consent.internal.ConsentRepository.ConnectionRow;
import com.woori.childasset.consent.internal.ConsentRepository.ConsentRow;
import com.woori.childasset.consent.internal.ConsentRepository.MemberRow;

import tools.jackson.databind.json.JsonMapper;

/**
 * finance-access-api.md §5: SHA-256 hex over a canonical, sorted description of the family-wide state
 * (members and roles, valid consents with normalized scope, usable connections). Actor, share level
 * toward the actor, evaluation time and session are excluded, so every guardian and node gets the
 * same value for the same state. Raw subject keys are hashed before they enter the digest input.
 */
final class AccessVersion {
    private AccessVersion() {
    }

    static String of(List<MemberRow> members, List<ConsentRow> validConsents, List<ConnectionRow> usableConnections,
                     JsonMapper json) {
        List<String> lines = new ArrayList<>();
        for (MemberRow m : members) {
            lines.add("M|" + m.userId() + "|" + m.role());
        }
        for (ConsentRow c : validConsents) {
            lines.add("C|" + c.id() + "|" + c.userId() + "|" + c.type() + "|" + c.policyVersion() + "|"
                    + time(c.expiresAt()) + "|" + json.writeValueAsString(c.scope().toJson()));
        }
        for (ConnectionRow c : usableConnections) {
            lines.add("S|" + c.id() + "|" + c.userId() + "|" + c.institutionCode() + "|" + c.sector() + "|"
                    + time(c.expiresAt()) + "|" + String.join(",", c.resourceKeys()) + "|" + sha256(c.subjectKey()));
        }
        Collections.sort(lines);
        return sha256(String.join("\n", lines));
    }

    private static String time(Instant instant) {
        return instant == null ? "-" : instant.toString();
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
