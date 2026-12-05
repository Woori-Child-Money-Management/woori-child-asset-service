package com.woori.childasset.consent.internal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.woori.childasset.consent.api.AllowedSource;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.consent.domain.MockInstitutions;
import com.woori.childasset.consent.domain.MockInstitutions.Institution;
import com.woori.childasset.consent.domain.MyDataInstitutionCatalog;
import com.woori.childasset.consent.domain.MyDataInstitutionCatalog.Group;
import com.woori.childasset.consent.internal.ConsentRepository.ConnectionRow;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.householdfinance.collection.MockMyDataClient;

@Service
class MyDataAssetDiscovery {
    private final ConsentRepository repository;
    private final MockMyDataClient mock;
    private final FinanceAccessApi financeAccess;

    MyDataAssetDiscovery(ConsentRepository repository, MockMyDataClient mock, FinanceAccessApi financeAccess) {
        this.repository = repository;
        this.mock = mock;
        this.financeAccess = financeAccess;
    }

    List<Group> institutions(UUID actorId) {
        return MyDataInstitutionCatalog.groups(discoverableInstitutions(mappedConnections(actorId)));
    }

    List<Result> discover(UUID actorId, UUID familyId, List<String> institutionCodes) {
        var own = mappedConnections(actorId);
        var supported = discoverableInstitutions(own).stream()
                .collect(Collectors.toMap(Institution::institutionCode, Function.identity()));
        if (institutionCodes == null || institutionCodes.isEmpty() || institutionCodes.size() > supported.size()
                || institutionCodes.stream().anyMatch(code -> !supported.containsKey(code))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        var allowed = financeAccess.getFinanceAccess(actorId, familyId).guardians().stream()
                .filter(guardian -> guardian.guardianId().equals(actorId))
                .flatMap(guardian -> guardian.allowedSources().stream())
                .filter(source -> {
                    var institution = supported.get(source.institutionCode());
                    return institution != null && institution.sector() == source.sector();
                })
                .collect(Collectors.toMap(AllowedSource::institutionCode, Function.identity()));
        if (!allowed.keySet().containsAll(institutionCodes)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        return new LinkedHashSet<>(institutionCodes).stream()
                .map(code -> discover(supported.get(code), allowed.get(code)))
                .toList();
    }

    private Result discover(Institution institution, AllowedSource source) {
        var assets = mock.listAssetKeys(Be2Grants.grant(source)).stream()
                .map(key -> "•••• " + key.substring(Math.max(0, key.length() - 4)))
                .toList();
        return new Result(institution, assets);
    }

    private Map<Institution, ConnectionRow> mappedConnections(UUID actorId) {
        return repository.connectionsOf(actorId).stream()
                .filter(connection -> connection.subjectKey() != null)
                .collect(Collectors.toMap(connection ->
                        MockInstitutions.institution(connection.institutionCode(), connection.sector()), Function.identity()));
    }

    private static List<Institution> discoverableInstitutions(Map<Institution, ConnectionRow> own) {
        // The original demo guardians still use their legacy mock institution codes.
        var legacy = Stream.of(
                MockInstitutions.institution("MOCK_BANK", com.woori.childasset.consent.api.Sector.BANK),
                MockInstitutions.institution("MOCK_CARD", com.woori.childasset.consent.api.Sector.CARD))
                .filter(own::containsKey);
        var external = MockInstitutions.supported().stream()
                .filter(institution -> !MockInstitutions.OWN_BANK_CODE.equals(institution.institutionCode()));
        return Stream.concat(external, legacy).toList();
    }

    record Result(Institution institution, List<String> assets) {}
}
