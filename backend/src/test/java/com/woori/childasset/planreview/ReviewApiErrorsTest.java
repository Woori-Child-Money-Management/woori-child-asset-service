package com.woori.childasset.planreview;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import com.woori.childasset.global.error.*;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class ReviewApiErrorsTest {
    @Test void closedEventHasAConflictJsonRatherThanAnAuthenticationError() throws Exception {
        var approvals=mock(ApprovalService.class);
        when(approvals.apply(any(),any(),any(),any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,"이미 종료된 안내예요."));
        var mvc=MockMvcBuilders.standaloneSetup(new ReviewController(mock(ReviewWorkflow.class),approvals)).setControllerAdvice(new ReviewApiErrors()).build();
        mvc.perform(post("/api/v1/review-events/"+UUID.randomUUID()+"/apply").principal(()->UUID.randomUUID().toString())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("{\"optionId\":\""+UUID.randomUUID()+"\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_409"));
    }
    @Test void otherFamilyIsForbiddenWithoutLeakingResourceDetails() throws Exception {
        var flow=mock(ReviewWorkflow.class);
        when(flow.detail(any(),any(),any())).thenThrow(new BusinessException(ErrorCode.FORBIDDEN));
        var mvc=MockMvcBuilders.standaloneSetup(new ReviewController(flow,mock(ApprovalService.class))).setControllerAdvice(new ReviewApiErrors()).build();
        mvc.perform(get("/api/v1/review-events/"+UUID.randomUUID()).principal(()->UUID.randomUUID().toString()))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
