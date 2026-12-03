package com.woori.childasset.family.api;

import java.util.UUID;

public record FamilyMembership(UUID familyId, UUID guardianId, FamilyRole role) {}
