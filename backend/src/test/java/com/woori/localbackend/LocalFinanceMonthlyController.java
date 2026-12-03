package com.woori.localbackend;

import java.security.Principal;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Access;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService;

@RestController
class LocalFinanceMonthlyController {
    static final String PATH = "/local/be4/families/{familyId}/finance-monthly-values";

    private final FinanceMonthlyQueryService monthly;
    private final Access access;

    LocalFinanceMonthlyController(FinanceMonthlyQueryService monthly, Access access) {
        this.monthly = monthly;
        this.access = access;
    }

    @GetMapping(PATH)
    Map<String, FinanceMonthlyQueryService.Report> read(Principal principal, @PathVariable("familyId") UUID familyId,
                                                       @RequestParam("from") String from, @RequestParam("to") String to,
                                                       @RequestParam(name = "scopeKey", required = false) String scopeKey) {
        try {
            access.requireConfirmedRead(UUID.fromString(principal.getName()), familyId);
            return Map.of("data", monthly.read(familyId, scopeKey, YearMonth.parse(from), YearMonth.parse(to)));
        } catch (AnalysisFailure failure) {
            var status = failure.code() == FailureCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.SERVICE_UNAVAILABLE;
            throw new ResponseStatusException(status);
        } catch (DateTimeException | IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid month range or scope key");
        }
    }
}
