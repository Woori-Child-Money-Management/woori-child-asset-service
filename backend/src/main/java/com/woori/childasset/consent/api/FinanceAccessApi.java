package com.woori.childasset.consent.api;

import java.util.UUID;

/**
 * Public BE1 finance access contract (docs/features/family-and-mydata/finance-access-api.md §2).
 * No consent is a normal result (collectable=false, NONE). Non-members get FORBIDDEN; storage
 * failures get UPSTREAM_UNAVAILABLE, which callers must not treat as "no consent".
 */
public interface FinanceAccessApi {

    /** Read-only evaluation without locks. */
    FinanceAccess getFinanceAccess(UUID actorId, UUID familyId);

    /**
     * For confirmations. Must run inside the caller's transaction (MANDATORY). Locks the families row
     * FOR UPDATE until the caller commits and reads every input with current (locking) reads.
     * Call it as the first business operation; avoid external HTTP/LLM calls while the lock is held.
     */
    FinanceAccess getFinanceAccessForUpdate(UUID actorId, UUID familyId);
}
