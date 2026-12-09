package com.woori.childasset.consent.domain;

import java.util.List;
import java.util.Map;

import com.woori.childasset.consent.api.Sector;

/** Display names of the Mock MyData institutions seeded in infra/database/mock. */
public final class MockInstitutions {
    public static final String OWN_BANK_CODE = "DEMO_WOORI_BANK";
    private static final Map<String, String> NAMES = Map.of(
            "MOCK_BANK", "모의은행", "MOCK_CARD", "모의카드",
            "DEMO_WOORI_BANK", "우리은행", "DEMO_SHINHAN_BANK", "신한은행",
            "DEMO_KB_BANK", "국민은행", "DEMO_IBK_BANK", "기업은행",
            "DEMO_WOORI_CARD", "우리카드", "DEMO_SHINHAN_CARD", "신한카드");

    public record Institution(String institutionCode, String institutionName, Sector sector) {}

    private static final List<Institution> SUPPORTED = List.of(
            institution("DEMO_WOORI_BANK", Sector.BANK), institution("DEMO_SHINHAN_BANK", Sector.BANK),
            institution("DEMO_KB_BANK", Sector.BANK), institution("DEMO_IBK_BANK", Sector.BANK),
            institution("DEMO_WOORI_CARD", Sector.CARD), institution("DEMO_SHINHAN_CARD", Sector.CARD));

    public static List<Institution> supported() {
        return SUPPORTED;
    }

    public static Institution institution(String code, Sector sector) {
        return new Institution(code, name(code), sector);
    }

    private MockInstitutions() {
    }

    public static String name(String institutionCode) {
        return NAMES.getOrDefault(institutionCode, institutionCode);
    }
}
