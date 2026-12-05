package com.woori.childasset.global.demo;

import com.woori.childasset.global.security.CurrentGuardian;
import com.woori.childasset.global.web.ApiResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;

@RestController
@Profile("local")
public class LocalDemoResetController {
    private final LocalDemoResetService service;
    public LocalDemoResetController(LocalDemoResetService service) { this.service = service; }
    @PostMapping("/api/v1/families/{familyId}/demo-reset")
    public ApiResponse<Map<String, Boolean>> reset(Principal principal, @PathVariable UUID familyId) {
        service.reset(CurrentGuardian.require(principal), familyId);
        return ApiResponse.of(Map.of("reset", true));
    }
}
