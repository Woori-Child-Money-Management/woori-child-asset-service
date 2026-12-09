package com.woori.childasset.portfolio.context.api;

import com.woori.childasset.portfolio.context.application.ContextException;
import com.woori.childasset.portfolio.context.application.InvestmentProfile;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import com.woori.childasset.portfolio.context.application.ProfileInput;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/investment-profile")
public class InvestmentProfileController {

    private final InvestmentProfileService profiles;

    public InvestmentProfileController(InvestmentProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public Success<ProfileResult> get(Principal principal) {
        UUID userId = guardian(principal);
        return new Success<>(new ProfileResult(profiles.findLatest(userId).map(ProfileResponse::from).orElse(null)));
    }

    @PutMapping
    public Success<ProfileResponse> put(Principal principal, @RequestBody ProfileRequest request) {
        UUID userId = guardian(principal);
        var assessment = request.preferenceAssessment() == null ? ProfileInput.PreferenceAssessment.FINAL
                : parse(ProfileInput.PreferenceAssessment.class, request.preferenceAssessment(), "preferenceAssessment");
        var input = new ProfileInput(parse(ProfileInput.InvestmentType.class, request.investmentType(), "investmentType"),
                parse(ProfileInput.PreferenceType.class, request.preferenceType(), "preferenceType"),
                integerScore(request.incomeStabilityScore()), assessment);
        return new Success<>(ProfileResponse.from(profiles.save(userId, input)));
    }

    private static UUID guardian(Principal principal) {
        if (principal != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ignored) {
                // Preserve the portfolio module's public authentication error contract.
            }
        }
        throw ContextException.unauthenticated();
    }

    private Integer integerScore(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < 0 || node.intValue() > 4) {
            throw ContextException.invalid("incomeStabilityScore");
        }
        return node.intValue();
    }

    private <E extends Enum<E>> E parse(Class<E> type, String value, String field) {
        if (value != null) {
            try {
                return Enum.valueOf(type, value);
            } catch (IllegalArgumentException ignored) {
                // Return the public validation error for unrecognized values.
            }
        }
        throw ContextException.invalid(field);
    }

    public record Success<T>(T data) {
    }

    public record ProfileResult(ProfileResponse profile) {
    }

    public record ProfileRequest(String investmentType, String preferenceType, JsonNode incomeStabilityScore,
                                 String preferenceAssessment) {
    }

    public record ProfileResponse(ProfileInput.InvestmentType investmentType, ProfileInput.PreferenceType preferenceType,
                                  int profileVersion, Instant updatedAt, Integer incomeStabilityScore,
                                  ProfileInput.PreferenceAssessment preferenceAssessment) {

        private static ProfileResponse from(InvestmentProfile profile) {
            return new ProfileResponse(profile.investmentType(), profile.preferenceType(), profile.profileVersion(),
                    profile.updatedAt(), profile.incomeStabilityScore(), profile.preferenceAssessment());
        }
    }
}
