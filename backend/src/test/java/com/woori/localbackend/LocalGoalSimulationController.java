package com.woori.localbackend;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.woori.childasset.householdfinance.goal.InitialPlanController;
import com.woori.childasset.householdfinance.goal.InitialPlanService;

@RestController
class LocalGoalSimulationController {
    static final String PATH = InitialPlanController.DRAFT_PATH + "/demo-simulation";
    private final InitialPlanService service;

    LocalGoalSimulationController(InitialPlanService service) {
        this.service = service;
    }

    @GetMapping(PATH)
    Map<String, ?> find(Principal principal, @PathVariable UUID familyId, @PathVariable UUID compositionRef) {
        var draft = service.read(UUID.fromString(principal.getName()), familyId, compositionRef);
        return Map.of("data", Map.of("simulationId", InMemoryGoals.simulationId(compositionRef, draft.draftVersion()),
                "draftVersion", draft.draftVersion()));
    }
}
