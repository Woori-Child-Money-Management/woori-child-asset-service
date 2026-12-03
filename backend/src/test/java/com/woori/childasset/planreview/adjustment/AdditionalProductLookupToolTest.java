package com.woori.childasset.planreview.adjustment;

import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AdditionalProductLookupToolTest {
    private final AdditionalProductLookupTool.Request request = new AdditionalProductLookupTool.Request(
            UUID.randomUUID(), 1, 30_000, 9);
    private final AdditionalProductLookupTool.CandidateSource source =
            mock(AdditionalProductLookupTool.CandidateSource.class);

    private String invokeTool() {
        var callbacks = ToolCallbacks.from(new AdditionalProductLookupTool(request, source));
        assertThat(callbacks).hasSize(1);
        var callback = callbacks[0];
        assertThat(callback.getToolDefinition().name()).isEqualTo("findAdditionalProductCandidates");
        return callback.call("{}");
    }

    @Test
    void returnsMockCandidateForNineMonthsAtThirtyThousandWon() {
        var candidate = new AdditionalProductLookupTool.Candidate(
                "MOCK-SAVINGS-09", "모의 9개월 적금", "월 3만 원 납입 가능, 목표 시점에 만기 수령");
        when(source.find(request)).thenReturn(List.of(candidate));

        assertThat(invokeTool()).contains("MOCK-SAVINGS-09", "모의 9개월 적금", "목표 시점에 만기 수령");
        verify(source).find(request);
    }

    @Test
    void returnsEmptyListWhenNoProductMatchesSameBudgetAndTerm() {
        when(source.find(request)).thenReturn(List.of());

        assertThat(invokeTool()).isEqualTo("[]");
        verify(source).find(request);
    }
}
