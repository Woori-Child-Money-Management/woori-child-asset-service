package com.woori.childasset.portfolio.context.api;

import com.woori.childasset.global.config.SecurityConfig;
import com.woori.childasset.portfolio.context.application.InvestmentProfile;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import com.woori.childasset.portfolio.context.application.ProfileInput;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.BALANCED_UNKNOWN;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = InvestmentProfileController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class))
class InvestmentProfileControllerTests {

    private static final String PATH = "/api/v1/me/investment-profile";
    private static final UUID USER = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UsernamePasswordAuthenticationToken AUTH =
            UsernamePasswordAuthenticationToken.authenticated(USER, null, List.of());

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private InvestmentProfileService profiles;

    @Test
    void returnsNullBeforeFirstSave() throws Exception {
        when(profiles.findLatest(USER)).thenReturn(Optional.empty());

        mvc.perform(get(PATH).with(authentication(AUTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile").value(nullValue()));
    }

    @Test
    void rejectsAuthenticationWithoutAnAdaptedGuardianId() throws Exception {
        var otherPrincipal = UsernamePasswordAuthenticationToken.authenticated("unmapped principal", null, List.of());

        mvc.perform(get(PATH).with(authentication(otherPrincipal)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(profiles);
    }

    @Test
    void savesTheAuthenticatedProfileAndKeepsProvisionalPreferenceDistinct() throws Exception {
        var input = new ProfileInput(BALANCED_RISK, BALANCED, 0, BALANCED_UNKNOWN);
        when(profiles.save(USER, input)).thenReturn(new InvestmentProfile(UUID.randomUUID(), 2, BALANCED_RISK,
                BALANCED, 0, BALANCED_UNKNOWN, Instant.parse("2026-12-02T00:00:00Z")));

        mvc.perform(put(PATH).with(authentication(AUTH)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"investmentType":"BALANCED_RISK","preferenceType":"BALANCED",
                                 "incomeStabilityScore":0,"preferenceAssessment":"BALANCED_UNKNOWN"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileVersion").value(2))
                .andExpect(jsonPath("$.data.incomeStabilityScore").value(0))
                .andExpect(jsonPath("$.data.preferenceAssessment").value("BALANCED_UNKNOWN"));
    }

    @Test
    void rejectsFractionalAndOutOfRangeScores() throws Exception {
        for (String score : List.of("3.5", "5", "\"3\"")) {
            mvc.perform(put(PATH).with(authentication(AUTH)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"investmentType":"BALANCED_RISK","preferenceType":"BALANCED",
                                     "incomeStabilityScore":%s}
                                    """.formatted(score)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.details.field").value("incomeStabilityScore"));
        }
        verifyNoInteractions(profiles);
    }
}
