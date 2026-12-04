package com.woori.childasset.planreview.integration;

import com.woori.childasset.family.api.*;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

/** Reuses BE1/BE2's public permission ports; no consent is inferred from a saved event. */
@Component
@Profile("local")
public class JdbcReviewAccess implements ReviewPartners.Access {
    private final FamilyAccessApi families;
    private final FinanceAnalysisService.Access finance;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public JdbcReviewAccess(FamilyAccessApi families, FinanceAnalysisService.Access finance, JdbcTemplate db, ObjectMapper json) {
        this.families=families; this.finance=finance; this.db=db; this.json=json;
    }
    public void requireFamily(UUID user, UUID family, boolean manage) {
        families.requirePermission(user, family, manage ? FamilyPermission.REQUEST_REVIEW : FamilyPermission.VIEW_FAMILY);
    }
    public void requireChild(UUID user, UUID family, UUID child, boolean manage) {
        requireFamily(user,family,manage);
        if (db.queryForObject("SELECT COUNT(*) FROM children WHERE id=? AND family_id=?",Integer.class,child.toString(),family.toString())!=1)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @Override
    public void requirePlanOwner(UUID user, UUID family) {
        families.requirePermission(user, family, FamilyPermission.APPROVE_PLAN);
    }
    public void requireGoal(UUID user, UUID goal) {
        var ids=db.queryForList("SELECT c.family_id FROM goals g JOIN children c ON c.id=g.child_id WHERE g.id=?",String.class,goal.toString());
        if(ids.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        requireFamily(user,UUID.fromString(ids.getFirst()),false);
    }
    public void requireScope(UUID user, UUID family, String key) {
        var snapshots=db.queryForList("SELECT scope_snapshot FROM finance_analysis_scopes WHERE family_id=? AND scope_key=?",String.class,family.toString(),key);
        if(snapshots.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var saved=json.readValue(snapshots.getFirst(), Scope.class);
        var current=finance.requireDraftRead(user,family);
        var allowed=finance.requireConfirmedRead(user,family);
        if(saved.version()==null || saved.grants()==null || !saved.version().equals(current.version()) || !allowed.containsAll(saved.grants()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"분석 범위의 현재 동의와 공유 권한을 확인해 주세요.");
    }
    public Set<UUID> currentApprovers(UUID family, UUID child) {
        return Set.copyOf(db.queryForList("SELECT user_id FROM family_members WHERE family_id=? AND status='ACTIVE'",String.class,family.toString()).stream().map(UUID::fromString).toList());
    }
    public record Scope(String version, Set<Grant> grants) {}
}
