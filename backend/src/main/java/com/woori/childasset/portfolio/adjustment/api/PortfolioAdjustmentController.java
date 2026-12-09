package com.woori.childasset.portfolio.adjustment.api;

import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentRequest;
import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentRequest.Item;
import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentResult;
import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentService;
import com.woori.childasset.portfolio.context.application.ContextException;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
public class PortfolioAdjustmentController {
    public static final String PATH = "/goals/{goalId}/simulations";

    private final PortfolioAdjustmentService adjustment;

    public PortfolioAdjustmentController(PortfolioAdjustmentService adjustment) {
        this.adjustment = adjustment;
    }

    @PostMapping(PATH)
    public Success preview(Principal principal, @PathVariable String goalId, @RequestBody Request request) {
        var actor = actor(principal);
        var goal = uuid(goalId, "goalId");
        return new Success(adjustment.preview(actor, goal, toInput(request)));
    }

    public static PortfolioAdjustmentRequest toInput(Request request) {
        if (request == null || request.items() == null || request.items().isEmpty()
                || request.items().size() > PortfolioAdjustmentRequest.MAX_ITEMS) {
            throw ContextException.invalid("items");
        }
        String mode = request.mode() == null ? "DEMO" : request.mode();
        if (!"DEMO".equals(mode)) {
            throw ContextException.invalid("mode");
        }
        Long revision = request.clientRevision() == null || request.clientRevision().isNull() ? null
                : integer(request.clientRevision(), "clientRevision", 0);
        return new PortfolioAdjustmentRequest(request.runId(), request.sourceCandidateId(),
                integer(request.monthlyBudgetKrw(), "monthlyBudgetKrw", 1), mode, revision,
                request.items().stream().map(PortfolioAdjustmentController::draftItem).toList());
    }

    private static Item draftItem(DraftItem item) {
        if (item == null || item.productId() == null || item.optionCode() == null || item.optionCode().isBlank()) {
            throw ContextException.invalid("items");
        }
        long months = integer(item.paymentMonths(), "paymentMonths", 1);
        if (months > Integer.MAX_VALUE) {
            throw ContextException.invalid("paymentMonths");
        }
        if (item.selected() != null && !item.selected().isNull() && !item.selected().isBoolean()) {
            throw ContextException.invalid("selected");
        }
        return new Item(item.productId(), item.optionCode(), integer(item.monthlyAmountKrw(), "monthlyAmountKrw", 0),
                (int) months, item.selected() == null || item.selected().asBoolean(true));
    }

    private static long integer(JsonNode value, String field, long minimum) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < minimum) {
            throw ContextException.invalid(field);
        }
        return value.longValue();
    }

    private static UUID actor(Principal principal) {
        if (principal != null && principal.getName() != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ignored) {
                // Authentication must supply the guardian UUID.
            }
        }
        throw ContextException.unauthenticated();
    }

    private static UUID uuid(String value, String field) {
        try {
            var id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Return the shared input error for malformed identifiers.
        }
        throw ContextException.invalid(field);
    }

    public record Request(UUID runId, UUID sourceCandidateId, JsonNode monthlyBudgetKrw, String mode,
                          JsonNode clientRevision, List<DraftItem> items) {}

    public record DraftItem(UUID productId, String optionCode, JsonNode monthlyAmountKrw, JsonNode paymentMonths,
                            JsonNode selected) {}

    public record Success(PortfolioAdjustmentResult data) {}
}
