package com.woori.childasset.consent.internal;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.woori.childasset.consent.api.AllowedSource;
import com.woori.childasset.consent.api.FinanceAccess;
import com.woori.childasset.consent.api.GuardianAccess;
import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;

/** Conversions from BE1 FinanceAccess to BE2 collection grants and failures. */
final class Be2Grants {
    private Be2Grants() {
    }

    static Grant grant(AllowedSource source) {
        return new Grant(source.subjectKey(), source.institutionCode(),
                com.woori.childasset.householdfinance.collection.CollectionAccess.Sector.valueOf(source.sector().name()),
                source.sector() == Sector.BANK ? source.accountKeys() : source.cardKeys());
    }

    /** Grants of collectable guardians that satisfy {@code guardianFilter}. */
    static Set<Grant> grants(FinanceAccess access, Predicate<GuardianAccess> guardianFilter) {
        return access.guardians().stream()
                .filter(GuardianAccess::collectable)
                .filter(guardianFilter)
                .flatMap(g -> g.allowedSources().stream())
                .map(Be2Grants::grant)
                .collect(Collectors.toUnmodifiableSet());
    }

    static List<Grant> allGrants(FinanceAccess access) {
        return List.copyOf(grants(access, g -> true));
    }

    /** BE2 controllers translate AnalysisFailure; storage failures stay distinct from "no consent". */
    static AnalysisFailure translate(BusinessException e) {
        return new AnalysisFailure(e.code() == ErrorCode.UPSTREAM_UNAVAILABLE
                ? FailureCode.UPSTREAM_UNAVAILABLE : FailureCode.FORBIDDEN);
    }
}
