package com.woori.childasset.portfolio.context.api;

import com.woori.childasset.global.config.SecurityConfig;
import com.woori.childasset.portfolio.context.application.InvestmentProfileService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InvestmentProfileController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("local")
class InvestmentProfileLocalSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean InvestmentProfileService profiles;

    @Test
    void demoHeaderReachesProfileThroughTheActualSecurityChain() throws Exception {
        UUID guardian = UUID.fromString("b1000000-0000-4000-8000-00000000000a");
        when(profiles.findLatest(guardian)).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/me/investment-profile")
                .header("X-Demo-Guardian-Id", guardian.toString())).andExpect(status().isOk());
    }

    @Test
    void profileStillRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/me/investment-profile")).andExpect(status().isUnauthorized());
    }
}
