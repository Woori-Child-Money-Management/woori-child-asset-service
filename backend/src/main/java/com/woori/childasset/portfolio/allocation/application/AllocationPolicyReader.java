package com.woori.childasset.portfolio.allocation.application;

import com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository.VersionConfig;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_POLICY;

@Component
class AllocationPolicyReader {

    private static final Pattern SHA_256_FORMAT = Pattern.compile("[a-fA-F0-9]{64}");
    private final ObjectMapper mapper;

    AllocationPolicyReader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    AllocationPolicy read(UUID id, VersionConfig row) {
        if (row.versionCode() == null || row.versionCode().isBlank() || row.configJson() == null
                || row.configHash() == null || !SHA_256_FORMAT.matcher(row.configHash()).matches()) {
            throw invalid("Policy metadata is incomplete or invalid");
        }

        JsonNode config;
        try {
            config = mapper.readTree(row.configJson());
        } catch (JacksonException e) {
            throw invalid("Policy config is not valid JSON");
        }
        JsonNode allocation = config.path("assetAllocation");
        var version = new AllocationResult.PolicyVersion(id, row.versionCode(), row.configHash());
        return new AllocationPolicy(version, readWeights(allocation.path("weights")),
                readInvestorCaps(allocation.path("investorCaps")), readPeriodCaps(allocation.path("periodCaps")));
    }

    private Map<InvestmentType, Map<PreferenceType, Map<AssetClass, Integer>>> readWeights(JsonNode node) {
        requireSize(node, InvestmentType.values().length, "weights");
        var result = new EnumMap<InvestmentType, Map<PreferenceType, Map<AssetClass, Integer>>>(InvestmentType.class);
        for (InvestmentType type : InvestmentType.values()) {
            JsonNode preferences = node.path(type.name());
            requireSize(preferences, PreferenceType.values().length, "weights." + type.name());
            var byPreference = new EnumMap<PreferenceType, Map<AssetClass, Integer>>(PreferenceType.class);
            for (PreferenceType preference : PreferenceType.values()) {
                JsonNode weights = preferences.path(preference.name());
                requireSize(weights, AssetClass.values().length, "weights." + type.name() + "." + preference.name());
                var byAsset = new EnumMap<AssetClass, Integer>(AssetClass.class);
                int total = 0;
                for (AssetClass asset : AssetClass.values()) {
                    int value = percent(weights, asset.name());
                    byAsset.put(asset, value);
                    total += value;
                }
                if (total != 100) {
                    throw invalid("Policy weights must total 100 for each investment type and preference");
                }
                byPreference.put(preference, Map.copyOf(byAsset));
            }
            result.put(type, Map.copyOf(byPreference));
        }
        return Map.copyOf(result);
    }

    private Map<InvestmentType, AllocationResult.RiskCaps> readInvestorCaps(JsonNode node) {
        requireSize(node, InvestmentType.values().length, "investorCaps");
        var result = new EnumMap<InvestmentType, AllocationResult.RiskCaps>(InvestmentType.class);
        for (InvestmentType type : InvestmentType.values()) {
            result.put(type, caps(node.path(type.name())));
        }
        return Map.copyOf(result);
    }

    private List<AllocationPolicy.PeriodCap> readPeriodCaps(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            throw invalid("Policy periodCaps must contain at least one period");
        }
        List<AllocationPolicy.PeriodCap> result = new ArrayList<>();
        int previous = 0;
        for (JsonNode period : node) {
            JsonNode end = period.path("throughMonths");
            if (!end.isIntegralNumber() || !end.canConvertToInt() || end.intValue() <= previous) {
                throw invalid("Policy periodCaps must have strictly increasing positive throughMonths");
            }
            previous = end.intValue();
            result.add(new AllocationPolicy.PeriodCap(previous, caps(period)));
        }
        return List.copyOf(result);
    }

    private AllocationResult.RiskCaps caps(JsonNode node) {
        return new AllocationResult.RiskCaps(percent(node, "investmentPercent"), percent(node, "equityPercent"),
                percent(node, "insurancePercent"), percent(node, "combinedPercent"));
    }

    private int percent(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0 || value.intValue() > 100) {
            throw invalid("Policy requires an integer percentage from 0 to 100 for " + field);
        }
        return value.intValue();
    }

    private void requireSize(JsonNode node, int size, String field) {
        if (!node.isObject() || node.size() != size) {
            throw invalid("Policy is missing expected entries in " + field);
        }
    }

    private AllocationException invalid(String message) {
        return new AllocationException(INVALID_POLICY, message);
    }
}
