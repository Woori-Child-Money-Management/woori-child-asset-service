package com.woori.childasset.householdfinance.goal;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.goal.GoalFailure.Code;
import com.woori.childasset.householdfinance.goal.InitialPlan.Create;
import com.woori.childasset.householdfinance.goal.InitialPlan.Edit;
import com.woori.childasset.householdfinance.goal.InitialPlan.Confirm;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@ConditionalOnExpression("${household-finance.goal.enabled:false} || ${household-finance.goal.jdbc-enabled:false}")
public class InitialPlanController {
    public static final String PATH = "/api/v1/families/{familyId}/initial-plans";
    public static final String DRAFT_PATH = PATH + "/{compositionRef}";
    public static final String CONFIRM_PATH = DRAFT_PATH + "/confirmations";
    public static final String ACTIVE_GOAL_PATH = "/api/v1/children/{childId}/goals/active";
    public static final String GOAL_PATH = "/api/v1/goals/{goalId}";
    private final InitialPlanService service;
    private final ObjectMapper mapper;

    public InitialPlanController(InitialPlanService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @PostMapping(PATH)
    ResponseEntity<?> create(Principal principal, @PathVariable String familyId, @RequestHeader("Idempotency-Key") String key,
                             @RequestBody JsonNode body) {
        UUID actor = actor(principal);
        validateIntegers(body);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data",
                service.create(actor, uuid(familyId), uuid(key), mapper.treeToValue(body, Create.class))));
    }

    @GetMapping(DRAFT_PATH)
    ResponseEntity<?> read(Principal principal, @PathVariable String familyId, @PathVariable String compositionRef) {
        return ResponseEntity.ok(Map.of("data", service.read(actor(principal), uuid(familyId), uuid(compositionRef))));
    }

    @PatchMapping(DRAFT_PATH)
    ResponseEntity<?> edit(Principal principal, @PathVariable String familyId, @PathVariable String compositionRef,
                           @RequestBody JsonNode body) {
        UUID actor = actor(principal);
        validateIntegers(body);
        requireInteger(body.path("expectedDraftVersion"));
        return ResponseEntity.ok(Map.of("data", service.edit(actor, uuid(familyId), uuid(compositionRef),
                mapper.treeToValue(body, Edit.class))));
    }

    @PostMapping(CONFIRM_PATH)
    ResponseEntity<?> confirm(Principal principal, @PathVariable String familyId, @PathVariable String compositionRef,
                              @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        UUID actor = actor(principal);
        requireInteger(body.path("expectedDraftVersion"));
        var result = service.confirm(actor, uuid(familyId), uuid(compositionRef), uuid(key),
                mapper.treeToValue(body, Confirm.class));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", result));
    }

    @GetMapping(ACTIVE_GOAL_PATH)
    ResponseEntity<?> activeGoal(Principal principal, @PathVariable String childId) {
        return ResponseEntity.ok(Map.of("data", service.activeGoal(actor(principal), uuid(childId))));
    }

    @DeleteMapping(GOAL_PATH)
    ResponseEntity<Void> deactivate(Principal principal, @PathVariable String goalId) {
        service.deactivate(actor(principal), uuid(goalId));
        return ResponseEntity.noContent().build();
    }

    private static void validateIntegers(JsonNode body) {
        var goal = body.path("goal");
        requireInteger(goal.path("targetAmountKrw"));
        requireInteger(goal.path("durationMonths"));
        requireInteger(goal.path("monthlyBudgetKrw"));
    }

    private static void requireInteger(JsonNode value) {
        if (!value.isMissingNode() && !value.isNull() && !value.isIntegralNumber()) {
            throw new GoalFailure(Code.INVALID_INPUT);
        }
    }

    static UUID actor(Principal principal) {
        try {
            if (principal != null) {
                return uuid(principal.getName());
            }
        } catch (GoalFailure ignored) {
            // An authenticated principal must carry a valid guardian ID.
        }
        throw new GoalFailure(Code.UNAUTHENTICATED);
    }

    static UUID uuid(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Report malformed IDs with the common API error.
        }
        throw new GoalFailure(Code.INVALID_INPUT);
    }

    @ExceptionHandler(GoalFailure.class)
    static ResponseEntity<?> failure(GoalFailure failure) {
        return failure.details().isEmpty() ? error(failure.code()) : error(failure.code(), failure.details());
    }

    @ExceptionHandler(com.woori.childasset.portfolio.recommendation.application.RecommendationException.class)
    static ResponseEntity<?> portfolioFailure(
            com.woori.childasset.portfolio.recommendation.application.RecommendationException failure) {
        return switch (failure.code()) {
            case FORBIDDEN -> error(Code.FORBIDDEN);
            case NOT_FOUND, PLAN_NOT_CONFIRMABLE -> error(Code.PLAN_NOT_CONFIRMABLE);
            case BUDGET_EXCEEDED -> error(Code.BUDGET_EXCEEDED, failure.details());
            case STALE_CONTEXT, APPROVAL_EXPIRED, REVISION_CONFLICT, IDEMPOTENCY_CONFLICT -> error(Code.STALE_CONTEXT);
            case DATA_CONFLICT -> error(Code.DATA_CONFLICT);
            case UPSTREAM_UNAVAILABLE -> error(Code.UPSTREAM_UNAVAILABLE);
        };
    }

    @ExceptionHandler(AnalysisFailure.class)
    static ResponseEntity<?> financeFailure(AnalysisFailure failure) {
        return error(switch (failure.code()) {
            case FORBIDDEN -> Code.FORBIDDEN;
            case STALE_CONTEXT -> Code.STALE_CONTEXT;
            default -> Code.UPSTREAM_UNAVAILABLE;
        });
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, tools.jackson.core.JacksonException.class,
            org.springframework.web.bind.MissingRequestHeaderException.class})
    static ResponseEntity<?> malformedRequest() {
        return error(Code.INVALID_INPUT);
    }

    @ExceptionHandler(DataAccessException.class)
    static ResponseEntity<?> storageUnavailable() {
        return error(Code.UPSTREAM_UNAVAILABLE);
    }

    private static ResponseEntity<?> error(Code code) {
        Map<String, String> details = code == Code.NO_ACCESSIBLE_CONFIRMED
                ? Map.of("nextAction", "START_ANALYSIS") : Map.of();
        return error(code, details);
    }

    private static ResponseEntity<?> error(Code code, Map<String, ?> details) {
        return ResponseEntity.status(code.status).body(Map.of("code", code.name(), "message", code.message,
                "details", details, "traceId", UUID.randomUUID().toString()));
    }
}
