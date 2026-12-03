package com.woori.childasset.portfolio.plan.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Reads current BE1 permissions and final BE2 G05 or BE4 R06 approval from the shared service transaction. */
public interface PlanAuthorization {
    boolean canRead(UUID actorId, UUID familyId, UUID goalId);

    /** Returns a grant only for the verified last confirmation of the exact scope and identical simulation. */
    Optional<Approval> findFinalApproval(Scope scope);

    record Scope(UUID actorId, UUID familyId, UUID goalId, UUID simulationId, int expectedRevision) {}

    record Approval(Instant expiresAt) {}
}
