package com.woori.childasset.consent.api;

import java.util.List;
import java.util.UUID;

/**
 * @param collectionConsent valid MYDATA_CONNECTION, or null
 * @param analysisConsent   valid ANALYSIS, or null
 * @param collectable       both consents valid and at least one allowed source
 * @param allowedSources    filled only when both consents are valid
 * @param shareLevelToActor how much of this guardian's information the actor may see
 */
public record GuardianAccess(UUID guardianId, ConsentRef collectionConsent, ConsentRef analysisConsent,
                             boolean collectable, List<AllowedSource> allowedSources, ShareLevel shareLevelToActor) {
    public GuardianAccess {
        allowedSources = List.copyOf(allowedSources);
    }
}
