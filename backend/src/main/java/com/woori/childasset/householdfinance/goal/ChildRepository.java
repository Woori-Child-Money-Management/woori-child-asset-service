package com.woori.childasset.householdfinance.goal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@FunctionalInterface
public interface ChildRepository {
    // Official child registrations for this family. Initial composition drafts are stored separately.
    List<ChildSummary> findRegisteredByFamilyId(UUID familyId);

    record ChildSummary(UUID childId, String displayName, LocalDate birthDate) {}
}
