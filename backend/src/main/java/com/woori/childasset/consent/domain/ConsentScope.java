package com.woori.childasset.consent.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

import com.woori.childasset.consent.api.DataType;
import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.api.ShareLevel;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/**
 * Validated, normalized scope_snapshot per consent type (consent.md §1). Equal scopes compare equal
 * regardless of request field or list order.
 */
public sealed interface ConsentScope {

    /** JSON-ready representation with a fixed key and element order. */
    Map<String, Object> toJson();

    record Mydata(List<Source> sources) implements ConsentScope {
        public Mydata {
            sources = List.copyOf(sources);
        }

        @Override
        public Map<String, Object> toJson() {
            List<Object> list = new ArrayList<>();
            for (Source s : sources) {
                var item = new LinkedHashMap<String, Object>();
                item.put("institutionCode", s.institutionCode());
                item.put("sector", s.sector().name());
                item.put("dataTypes", s.dataTypes().stream().map(Enum::name).toList());
                list.add(item);
            }
            return Map.of("sources", list);
        }
    }

    record Source(String institutionCode, Sector sector, SortedSet<DataType> dataTypes) {
        public Source {
            dataTypes = new TreeSet<>(dataTypes);
        }
    }

    record Analysis() implements ConsentScope {
        @Override
        public Map<String, Object> toJson() {
            return Map.of();
        }
    }

    record Share(ShareLevel level, UUID recipientGuardianId) implements ConsentScope {
        @Override
        public Map<String, Object> toJson() {
            var json = new LinkedHashMap<String, Object>();
            json.put("level", level.name());
            json.put("recipientGuardianId", recipientGuardianId.toString());
            return json;
        }
    }

    /** Parses a request or stored scope. Malformed input is INVALID_INPUT; per-key limits are UNSUPPORTED_SCOPE. */
    static ConsentScope parse(ConsentType type, Object raw) {
        Map<?, ?> scope = raw == null ? Map.of() : asMap(raw);
        return switch (type) {
            case MYDATA_CONNECTION -> collection(scope);
            case ANALYSIS -> {
                if (!scope.isEmpty()) {
                    throw invalid();
                }
                yield new Analysis();
            }
            case FAMILY_SHARE -> share(scope);
        };
    }

    private static Mydata collection(Map<?, ?> scope) {
        onlyKeys(scope, Set.of("sources"));
        if (!(scope.get("sources") instanceof Collection<?> rawSources) || rawSources.isEmpty()) {
            throw invalid();
        }
        List<Source> sources = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object rawSource : rawSources) {
            Map<?, ?> source = asMap(rawSource);
            if (source.containsKey("accountKeys") || source.containsKey("cardKeys")) {
                // Individual account/card selection is a later scope; never widen it to the whole institution.
                throw new BusinessException(ErrorCode.UNSUPPORTED_SCOPE);
            }
            onlyKeys(source, Set.of("institutionCode", "sector", "dataTypes"));
            String institution = text(source.get("institutionCode"), 40);
            Sector sector = enumValue(Sector.class, source.get("sector"));
            if (!(source.get("dataTypes") instanceof Collection<?> rawTypes) || rawTypes.isEmpty()) {
                throw invalid();
            }
            EnumSet<DataType> types = EnumSet.noneOf(DataType.class);
            for (Object rawType : rawTypes) {
                DataType dataType = enumValue(DataType.class, rawType);
                if (dataType.sector() != sector || !types.add(dataType)) {
                    throw invalid();
                }
            }
            if (!seen.add(institution + "/" + sector)) {
                throw invalid();
            }
            sources.add(new Source(institution, sector, new TreeSet<>(types)));
        }
        sources.sort(Comparator.comparing(Source::institutionCode).thenComparing(Source::sector));
        return new Mydata(sources);
    }

    private static Share share(Map<?, ?> scope) {
        onlyKeys(scope, Set.of("level", "recipientGuardianId"));
        ShareLevel level = enumValue(ShareLevel.class, scope.get("level"));
        if (level != ShareLevel.SUMMARY && level != ShareLevel.DETAIL) {
            throw invalid();
        }
        try {
            return new Share(level, UUID.fromString(text(scope.get("recipientGuardianId"), 36)));
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static Map<?, ?> asMap(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            return map;
        }
        throw invalid();
    }

    private static void onlyKeys(Map<?, ?> map, Set<String> allowed) {
        if (!allowed.containsAll(map.keySet())) {
            throw invalid();
        }
    }

    private static String text(Object value, int maxLength) {
        if (value instanceof String s && !s.isBlank() && s.length() <= maxLength) {
            return s;
        }
        throw invalid();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, Object value) {
        try {
            return Enum.valueOf(type, text(value, 40));
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_INPUT);
    }
}
