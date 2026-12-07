package com.woori.childasset.householdfinance.analysis;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;

@RestController
@Profile("local")
@ConditionalOnProperty(name = "household-finance.analysis.enabled", havingValue = "true")
public class LocalAnalysisPeriodController {
    public record Period(String period) {}
    private final FinanceAnalysisController controller; private final LocalAnalysisPeriod period;
    private final Instant baselineInstant;
    private final Instant followUpInstant;

    public LocalAnalysisPeriodController(FinanceAnalysisController controller, LocalAnalysisPeriod period,
            @Value("${mock.analysis.baseline-instant:2026-01-01T01:00:00Z}") Instant baselineInstant,
            @Value("${mock.analysis.follow-up-instant:2026-04-01T01:00:00Z}") Instant followUpInstant) {
        this.controller = controller;
        this.period = period;
        this.baselineInstant = baselineInstant;
        this.followUpInstant = followUpInstant;
    }
    @PostMapping("/api/v1/families/{familyId}/demo-finance-analyses")
    public ResponseEntity<?> start(Principal principal,@PathVariable String familyId,@RequestHeader("Idempotency-Key") String key,@RequestBody Period body){
        Instant at=switch(body.period()==null?"":body.period()) {
            case "BASELINE" -> baselineInstant;
            case "FOLLOW_UP" -> followUpInstant;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"시연 기간을 확인해 주세요.");
        };
        // Normal BE1 access, HTTP collection, quality checks, classification and confirmation are unchanged.
        return period.at(at,()->controller.start(principal,familyId,key,Map.of()));
    }
    @ExceptionHandler(FinanceAnalysisService.AnalysisFailure.class)
    ResponseEntity<?> failure(FinanceAnalysisService.AnalysisFailure failure){return controller.failure(failure);}
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<?> storage(){return controller.storageUnavailable();}
    @ExceptionHandler({ResponseStatusException.class,org.springframework.http.converter.HttpMessageNotReadableException.class,org.springframework.web.bind.MissingRequestHeaderException.class})
    ResponseEntity<?> invalid(Exception failure){return controller.invalidInput();}

}
