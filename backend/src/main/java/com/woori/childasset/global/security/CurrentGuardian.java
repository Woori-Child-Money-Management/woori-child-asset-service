package com.woori.childasset.global.security;

import java.security.Principal;
import java.util.UUID;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/** Resolves the authenticated guardian id. Request bodies are never trusted as the actor. */
public final class CurrentGuardian {
    private CurrentGuardian() {
    }

    public static UUID require(Principal principal) {
        if (principal == null) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
    }
}
