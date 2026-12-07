package com.woori.childasset.planreview.integration;
import com.woori.childasset.family.api.*;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class JdbcReviewAccessTest {
    @Test void legacyEmptyScopeFailsClosedInsteadOfCrashingTheMonthlyWorker() {
        var db=mock(JdbcTemplate.class);var finance=mock(FinanceAnalysisService.Access.class);
        UUID user=UUID.randomUUID(),family=UUID.randomUUID();
        when(db.queryForList(anyString(),eq(String.class),eq(family.toString()),eq("scope"))).thenReturn(List.of("{}"));
        when(finance.requireDraftRead(user,family)).thenReturn(new FinanceAnalysisService.AccessSnapshot("v1",1,false,Set.of(),Map.of()));
        when(finance.requireConfirmedRead(user,family)).thenReturn(Set.of());
        var access=new JdbcReviewAccess(mock(FamilyAccessApi.class),finance,db,JsonMapper.builder().build());
        assertThatThrownBy(()->access.requireScope(user,family,"scope")).isInstanceOf(ResponseStatusException.class)
                .satisfies(e->assertThat(((ResponseStatusException)e).getStatusCode().value()).isEqualTo(403));
    }
    @Test void changedConsentVersionCannotReadAnOldEvent() {
        var db=mock(JdbcTemplate.class);var finance=mock(FinanceAnalysisService.Access.class);
        UUID user=UUID.randomUUID(),family=UUID.randomUUID();
        when(db.queryForList(anyString(),eq(String.class),eq(family.toString()),eq("scope"))).thenReturn(List.of("{\"version\":\"old\",\"grants\":[]}"));
        when(finance.requireDraftRead(user,family)).thenReturn(new FinanceAnalysisService.AccessSnapshot("new",1,false,Set.of(),Map.of()));
        when(finance.requireConfirmedRead(user,family)).thenReturn(Set.of());
        var access=new JdbcReviewAccess(mock(FamilyAccessApi.class),finance,db,JsonMapper.builder().build());
        assertThatThrownBy(()->access.requireScope(user,family,"scope")).isInstanceOf(ResponseStatusException.class);
    }
}
