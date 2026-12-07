package com.woori.childasset.planreview;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool.Candidate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class IncreaseRecommendationControllerTest {
    private final IncreaseRecommendationService service = mock(IncreaseRecommendationService.class);
    private final UUID actor = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID child = UUID.randomUUID();
    private final String path = "/api/v1/review-events/" + event + "/additional-product-recommendations";
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new IncreaseRecommendationController(service))
            .setControllerAdvice(new ReviewApiErrors()).build();

    @Test
    void passesEachEnteredBudgetInWonAndReturnsTheCandidates() throws Exception {
        when(service.find(actor, event, child, 40_000L))
                .thenReturn(List.of(new Candidate("product-a", "시연 상품", "평가 근거", "MONTHLY", 20_000L)));
        when(service.find(actor, event, child, 47_391L)).thenReturn(List.of());

        postBudget("40000").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].monthlyKrw").value(20_000));
        postBudget("47391").andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());

        verify(service).find(actor, event, child, 40_000L);
        verify(service).find(actor, event, child, 47_391L);
    }

    @Test
    void rejectsFractionalOrNonPositiveAmounts() throws Exception {
        for (String amount : List.of("40000.5", "0", "-1", "null")) {
            postBudget(amount).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    private ResultActions postBudget(String amount) throws Exception {
        return mvc.perform(post(path).principal(actor::toString).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"childId":"%s","additionalMonthlyKrw":%s}
                        """.formatted(child, amount)));
    }
}
