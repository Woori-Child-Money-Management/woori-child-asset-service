package com.woori.childasset.consent.internal;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.woori.childasset.consent.domain.MyDataInstitutionCatalog.Group;
import com.woori.childasset.consent.internal.ConsentViews.ConnectionList;
import com.woori.childasset.consent.internal.ConsentViews.ConsentList;
import com.woori.childasset.consent.internal.ConsentViews.ConsentRequest;
import com.woori.childasset.consent.internal.ConsentViews.ConsentSummary;
import com.woori.childasset.global.security.CurrentGuardian;
import com.woori.childasset.global.web.ApiResponse;

/** F08~F11. */
@RestController
class ConsentController {
    private final ConsentService service;

    private final Be2FinanceAnalysisAccessAdapter analysisAccess;

    private final MyDataAssetDiscovery assetDiscovery;

    ConsentController(ConsentService service, Be2FinanceAnalysisAccessAdapter analysisAccess,
                      MyDataAssetDiscovery assetDiscovery) {
        this.service = service;
        this.analysisAccess = analysisAccess;
        this.assetDiscovery = assetDiscovery;
    }

    @GetMapping("/api/v1/families/{familyId}/finance-consents/analysis-readiness")
    ApiResponse<Be2FinanceAnalysisAccessAdapter.AnalysisReadiness> readiness(Principal principal,
                                                                             @PathVariable UUID familyId) {
        return ApiResponse.of(analysisAccess.analysisReadiness(CurrentGuardian.require(principal), familyId));
    }

    @GetMapping("/api/v1/families/{familyId}/finance-consents/me")
    ApiResponse<ConsentList> mine(Principal principal, @PathVariable UUID familyId) {
        return ApiResponse.of(service.myConsents(CurrentGuardian.require(principal), familyId));
    }

    /** 201 for a new consent row, 200 when the identical active consent already exists. */
    @PostMapping("/api/v1/families/{familyId}/finance-consents")
    ResponseEntity<ApiResponse<ConsentSummary>> register(Principal principal, @PathVariable UUID familyId,
                                                         @RequestBody ConsentRequest request) {
        var result = service.register(CurrentGuardian.require(principal), familyId, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.of(result.summary()));
    }

    @PostMapping("/api/v1/families/{familyId}/finance-consents/{consentId}/revoke")
    ApiResponse<ConsentSummary> revoke(Principal principal, @PathVariable UUID familyId,
                                       @PathVariable UUID consentId) {
        return ApiResponse.of(service.revoke(CurrentGuardian.require(principal), familyId, consentId));
    }

    @GetMapping("/api/v1/finance-connections/institutions")
    ApiResponse<List<Group>> institutions(Principal principal) {
        return ApiResponse.of(assetDiscovery.institutions(CurrentGuardian.require(principal)));
    }

    @PostMapping("/api/v1/families/{familyId}/finance-connections/me/assets")
    ApiResponse<List<MyDataAssetDiscovery.Result>> discoverAssets(Principal principal, @PathVariable UUID familyId,
                                                                   @RequestBody AssetRequest request) {
        return ApiResponse.of(assetDiscovery.discover(CurrentGuardian.require(principal), familyId, request.institutionCodes()));
    }

    record AssetRequest(List<String> institutionCodes) {}

    @GetMapping("/api/v1/finance-connections/me")
    ApiResponse<ConnectionList> connections(Principal principal) {
        return ApiResponse.of(service.myConnections(CurrentGuardian.require(principal)));
    }
}
