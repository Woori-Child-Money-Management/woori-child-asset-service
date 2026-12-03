package com.woori.childasset.consent.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.consent.api.AllowedSource;
import com.woori.childasset.consent.api.ConsentRef;
import com.woori.childasset.consent.api.DataType;
import com.woori.childasset.consent.api.FinanceAccess;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.consent.api.GuardianAccess;
import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.api.ShareLevel;
import com.woori.childasset.consent.domain.ConsentScope;
import com.woori.childasset.consent.domain.ConsentType;
import com.woori.childasset.consent.internal.ConsentRepository.ConnectionRow;
import com.woori.childasset.consent.internal.ConsentRepository.ConsentRow;
import com.woori.childasset.consent.internal.ConsentRepository.MemberRow;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

import tools.jackson.databind.json.JsonMapper;

/** Rules of finance-access-api.md §4. */
@Service
class FinanceAccessService implements FinanceAccessApi {
    private final ConsentRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    FinanceAccessService(ConsentRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public FinanceAccess getFinanceAccess(UUID actorId, UUID familyId) {
        return storage(() -> evaluate(actorId, familyId, false));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = BusinessException.class)
    public FinanceAccess getFinanceAccessForUpdate(UUID actorId, UUID familyId) {
        return storage(() -> {
            if (!repository.lockFamily(familyId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            return evaluate(actorId, familyId, true);
        });
    }

    private FinanceAccess evaluate(UUID actorId, UUID familyId, boolean locking) {
        List<MemberRow> members = repository.activeMembers(familyId, locking);
        MemberRow actor = members.stream().filter(m -> m.userId().equals(actorId)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        Instant now = clock.instant();
        List<UUID> memberIds = members.stream().map(MemberRow::userId).toList();
        // Consents of guardians who left are already revoked; filter by membership anyway.
        List<ConsentRow> consents = repository.activeConsentsOfFamily(familyId, now, locking).stream()
                .filter(c -> memberIds.contains(c.userId()))
                .toList();
        List<ConnectionRow> usable = repository.connectionsOfUsers(memberIds, locking).stream()
                .filter(c -> c.usable(now))
                .toList();

        List<GuardianAccess> guardians = new ArrayList<>();
        for (MemberRow member : members) {
            guardians.add(guardian(member.userId(), actorId, consents, usable));
        }
        return new FinanceAccess(familyId, actorId, actor.role(), guardians,
                AccessVersion.of(members, consents, usable, json), now);
    }

    private static GuardianAccess guardian(UUID guardianId, UUID actorId, List<ConsentRow> consents,
                                           List<ConnectionRow> usable) {
        Map<ConsentType, ConsentRow> own = new HashMap<>();
        for (ConsentRow c : consents) {
            if (c.userId().equals(guardianId)) {
                own.put(c.type(), c);
            }
        }
        ConsentRow collection = own.get(ConsentType.MYDATA_CONNECTION);
        ConsentRow analysis = own.get(ConsentType.ANALYSIS);
        List<AllowedSource> sources = collection == null || analysis == null ? List.of()
                : allowedSources(guardianId, (ConsentScope.Mydata) collection.scope(), usable);
        return new GuardianAccess(guardianId, ref(collection), ref(analysis), !sources.isEmpty(), sources,
                shareLevel(guardianId, actorId, own.get(ConsentType.FAMILY_SHARE)));
    }

    /** Consented scope ∩ CONNECTED unexpired connection ∩ supported data types. */
    private static List<AllowedSource> allowedSources(UUID guardianId, ConsentScope.Mydata scope,
                                                      List<ConnectionRow> usable) {
        List<AllowedSource> sources = new ArrayList<>();
        for (ConsentScope.Source source : scope.sources()) {
            usable.stream()
                    .filter(c -> c.userId().equals(guardianId) && c.institutionCode().equals(source.institutionCode())
                            && c.sector() == source.sector())
                    .findFirst()
                    .ifPresent(c -> {
                        Set<DataType> types = EnumSet.noneOf(DataType.class);
                        source.dataTypes().stream().filter(t -> t.sector() == c.sector()).forEach(types::add);
                        if (!types.isEmpty()) {
                            sources.add(new AllowedSource(c.id(), c.institutionCode(), c.sector(), c.subjectKey(), types,
                                    c.sector() == Sector.BANK ? c.resourceKeys() : Set.of(),
                                    c.sector() == Sector.CARD ? c.resourceKeys() : Set.of()));
                        }
                    });
        }
        return sources;
    }

    private static ShareLevel shareLevel(UUID guardianId, UUID actorId, ConsentRow share) {
        if (guardianId.equals(actorId)) {
            return ShareLevel.SELF;
        }
        if (share != null && share.scope() instanceof ConsentScope.Share s && s.recipientGuardianId().equals(actorId)) {
            return s.level();
        }
        return ShareLevel.NONE;
    }

    private static ConsentRef ref(ConsentRow consent) {
        return consent == null ? null
                : new ConsentRef(consent.id(), consent.policyVersion(), consent.grantedAt(), consent.expiresAt());
    }

    private static <T> T storage(Supplier<T> work) {
        try {
            return work.get();
        } catch (DataAccessException e) {
            throw new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE);
        }
    }
}
