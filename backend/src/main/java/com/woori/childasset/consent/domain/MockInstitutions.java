package com.woori.childasset.consent.domain;

import java.util.Map;

/** Display names of the Mock MyData institutions seeded in infra/database/mock. */
public final class MockInstitutions {
    private static final Map<String, String> NAMES = Map.of("MOCK_BANK", "모의은행", "MOCK_CARD", "모의카드");

    private MockInstitutions() {
    }

    public static String name(String institutionCode) {
        return NAMES.getOrDefault(institutionCode, institutionCode);
    }
}
