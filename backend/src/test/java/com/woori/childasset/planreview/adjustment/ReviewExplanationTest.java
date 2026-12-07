package com.woori.childasset.planreview.adjustment;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class ReviewExplanationTest {
    @Test void unverifiedModelNumbersAreNotPresentedAsCalculatedEvidence() {
        String result=SavingsReviewAgent.SavingsReviewTools.groundedReason("변경 상품 수를 줄이는 안이에요. 납입액을 5만 원에서 4만 원으로 줄여요.");
        assertThat(result).contains("변경 상품 수를 줄이는").doesNotContain("5만", "4만");
        assertThat(SavingsReviewAgent.SavingsReviewTools.groundedReason("예산은 1원입니다.")).doesNotContain("1원");
    }
}
