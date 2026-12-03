package com.woori.childasset.consent.api;

import java.util.Set;
import java.util.UUID;

/**
 * One consented, connected and unexpired Mock source. Keys are explicit: an empty set allows no
 * accounts/cards (BE2 treats it as out of scope). subjectKey is a Mock identifier, not a credential;
 * never serialize this record to clients, logs or LLM prompts.
 */
public record AllowedSource(UUID connectionId, String institutionCode, Sector sector, String subjectKey,
                            Set<DataType> dataTypes, Set<String> accountKeys, Set<String> cardKeys) {
    public AllowedSource {
        dataTypes = Set.copyOf(dataTypes);
        accountKeys = Set.copyOf(accountKeys);
        cardKeys = Set.copyOf(cardKeys);
    }

    @Override
    public String toString() {
        return "AllowedSource[" + connectionId + ", " + institutionCode + ", " + sector + "]";
    }
}
