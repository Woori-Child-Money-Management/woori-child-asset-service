package com.woori.childasset.consent.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.consent.api.DataType;
import com.woori.childasset.consent.domain.ConsentPolicyProperties;
import com.woori.childasset.consent.domain.ConsentScope;
import com.woori.childasset.consent.domain.ConsentStatus;
import com.woori.childasset.consent.domain.ConsentType;
import com.woori.childasset.consent.domain.MockInstitutions;
import com.woori.childasset.consent.internal.ConsentRepository.ConnectionRow;
import com.woori.childasset.consent.internal.ConsentRepository.ConsentRow;
import com.woori.childasset.consent.internal.ConsentViews.ConnectionList;
import com.woori.childasset.consent.internal.ConsentViews.ConsentList;
import com.woori.childasset.consent.internal.ConsentViews.ConsentRequest;
import com.woori.childasset.consent.internal.ConsentViews.ConsentSummary;
import com.woori.childasset.consent.internal.ConsentViews.FinanceConnectionSummary;
import com.woori.childasset.consent.internal.ConsentViews.Registered;
import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/**
 * F08~F11. Writes lock the family row first and run READ COMMITTED so every check after the lock
 * reads the latest committed state (consent.md §4, finance-access-api.md §5).
 */
@Service
class ConsentService {
    private final ConsentRepository consents;
    private final FamilyAccessApi familyAccess;
    private final ConsentPolicyProperties policy;
    private final Clock clock;

    ConsentService(ConsentRepository consents, FamilyAccessApi familyAccess, ConsentPolicyProperties policy,
                   Clock clock) {
        this.consents = consents;
        this.familyAccess = familyAccess;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    ConsentList myConsents(UUID actorId, UUID familyId) {
        familyAccess.requireActiveMember(actorId, familyId);
        Instant now = clock.instant();
        return new ConsentList(consents.consentsOf(familyId, actorId).stream().map(c -> summary(c, now)).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Registered register(UUID actorId, UUID familyId, ConsentRequest request) {
        ConsentType type = parseType(request.consentType());
        if (request.policyVersion() == null || request.policyVersion().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        boolean renew = Boolean.TRUE.equals(request.renew());
        if (renew && type != ConsentType.MYDATA_CONNECTION) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        ConsentScope scope = ConsentScope.parse(type, request.scope());

        lockAndRequireMember(actorId, familyId);
        if (!policy.currentVersion(type).equals(request.policyVersion())) {
            throw new BusinessException(ErrorCode.POLICY_VERSION_MISMATCH);
        }
        Instant now = clock.instant();
        List<ConnectionRow> selected = switch (scope) {
            case ConsentScope.Mydata mydata -> selectConnections(actorId, mydata);
            case ConsentScope.Share share -> {
                requireCoGuardian(actorId, familyId, share);
                yield List.of();
            }
            case ConsentScope.Analysis analysis -> List.of();
        };

        var current = consents.activeConsent(familyId, actorId, type, now);
        if (current.isPresent() && !renew && current.get().policyVersion().equals(request.policyVersion())
                && current.get().scope().equals(scope)) {
            return new Registered(summary(current.get(), now), false);
        }
        current.ifPresent(c -> consents.revokeConsent(c.id(), now));
        Instant expiresAt = type == ConsentType.MYDATA_CONNECTION ? now.plus(policy.collectionValidity()) : null;
        UUID consentId = UUID.randomUUID();
        consents.insertConsent(consentId, familyId, actorId, type, request.policyVersion(), scope, now, expiresAt);

        if (type == ConsentType.MYDATA_CONNECTION) {
            Set<UUID> keep = new HashSet<>();
            for (ConnectionRow connection : selected) {
                consents.connect(connection.id(), now, expiresAt);
                keep.add(connection.id());
            }
            for (ConnectionRow connection : consents.connectionsOf(actorId)) {
                if (!keep.contains(connection.id())) {
                    consents.disconnect(connection.id(), now);
                }
            }
        }
        ConsentRow saved = consents.findConsent(consentId).orElseThrow();
        return new Registered(summary(saved, now), true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    ConsentSummary revoke(UUID actorId, UUID familyId, UUID consentId) {
        lockAndRequireMember(actorId, familyId);
        ConsentRow consent = consents.findConsent(consentId)
                .filter(c -> c.familyId().equals(familyId) && c.userId().equals(actorId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Instant now = clock.instant();
        if (consent.status(now) != ConsentStatus.ACTIVE) {
            return summary(consent, now);
        }
        consents.revokeConsent(consentId, now);
        if (consent.type() == ConsentType.MYDATA_CONNECTION) {
            consents.disconnectAll(actorId, now);
        }
        return summary(consents.findConsent(consentId).orElseThrow(), now);
    }

    @Transactional(readOnly = true)
    ConnectionList myConnections(UUID actorId) {
        Instant now = clock.instant();
        return new ConnectionList(consents.connectionsOf(actorId).stream()
                .filter(c -> c.subjectKey() != null)
                .map(c -> connectionSummary(c, now))
                .toList());
    }

    static FinanceConnectionSummary connectionSummary(ConnectionRow connection, Instant now) {
        return new FinanceConnectionSummary(connection.id(), connection.institutionCode(),
                MockInstitutions.name(connection.institutionCode()), connection.sector(),
                "CONNECTED".equals(connection.status()) && !connection.usable(now) ? "EXPIRED" : connection.status(),
                connection.connectedAt() == null ? null : connection.expiresAt(), dataTypes(connection),
                MockInstitutions.OWN_BANK_CODE.equals(connection.institutionCode()));
    }

    private void lockAndRequireMember(UUID actorId, UUID familyId) {
        if (!consents.lockFamily(familyId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        familyAccess.requireActiveMember(actorId, familyId);
    }

    /** Every requested source must be one of the actor's own mapped Mock connections. */
    private List<ConnectionRow> selectConnections(UUID actorId, ConsentScope.Mydata scope) {
        Map<String, ConnectionRow> own = new HashMap<>();
        for (ConnectionRow c : consents.connectionsOf(actorId)) {
            if (c.subjectKey() != null) {
                own.put(c.institutionCode() + "/" + c.sector(), c);
            }
        }
        return scope.sources().stream()
                .map(s -> own.get(s.institutionCode() + "/" + s.sector()))
                .peek(c -> {
                    if (c == null) {
                        throw new BusinessException(ErrorCode.SOURCE_NOT_AVAILABLE);
                    }
                })
                .toList();
    }

    private void requireCoGuardian(UUID actorId, UUID familyId, ConsentScope.Share share) {
        UUID recipient = share.recipientGuardianId();
        if (recipient.equals(actorId) || !familyAccess.activeGuardianIds(familyId).contains(recipient)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    private static ConsentType parseType(String value) {
        return Arrays.stream(ConsentType.values())
                .filter(t -> t.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT));
    }

    private static List<DataType> dataTypes(ConnectionRow connection) {
        return Arrays.stream(DataType.values()).filter(d -> d.sector() == connection.sector()).toList();
    }

    static ConsentSummary summary(ConsentRow c, Instant now) {
        return new ConsentSummary(c.id(), c.type(), c.policyVersion(), c.scope().toJson(), c.status(now),
                c.grantedAt(), c.expiresAt(), c.revokedAt());
    }
}
