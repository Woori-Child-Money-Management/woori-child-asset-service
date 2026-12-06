package com.woori.childasset.planreview.adjustment;

import org.springframework.ai.tool.annotation.Tool;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 상승 검토에서 보호자가 신규 상품 비교를 선택했을 때 해당 계획 범위로 생성한다. */
public final class AdditionalProductLookupTool {
    public record Request(UUID planId, int revisionNo, long remainingMonthlyKrw, int remainingMonths) {
        public Request {
            Objects.requireNonNull(planId, "planId");
            if (remainingMonthlyKrw <= 0 || remainingMonths <= 0)
                throw new IllegalArgumentException("남은 월 예산과 목표까지의 개월 수는 양수여야 합니다.");
        }
    }

    public record Candidate(String productId, String productName, String reason,
                            String optionCode, Long monthlyKrw) {
        public Candidate(String productId, String productName, String reason) {
            this(productId, productName, reason, null, null);
        }
    }

    /** 해당 금액을 납입하고 목표 시점에 사용할 수 있는 후보와 근거를 반환한다. */
    @FunctionalInterface
    public interface CandidateSource {
        List<Candidate> find(Request request);
    }

    private final Request request;
    private final CandidateSource source;

    public AdditionalProductLookupTool(Request request, CandidateSource source) {
        this.request = Objects.requireNonNull(request);
        this.source = Objects.requireNonNull(source);
    }

    @Tool(name = "findAdditionalProductCandidates",
            description = "선택한 기존 계획의 남은 월 예산과 목표기간에 맞는 신규 상품 후보와 선정 근거를 조회한다. 후보가 없으면 빈 목록을 반환한다.")
    public List<Candidate> findAdditionalProductCandidates() {
        return List.copyOf(source.find(request));
    }
}
