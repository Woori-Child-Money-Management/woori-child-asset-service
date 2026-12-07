package com.woori.childasset.planreview.integration;
import com.woori.childasset.planreview.notification.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;

@Component
@Profile("local")
public class JdbcMonthlySignalSource implements MonthlySignalBatch.Source {
    private final JdbcTemplate db; private final ObjectMapper json; private final JdbcReviewAccess access;
    private final Clock signalClock;

    public JdbcMonthlySignalSource(JdbcTemplate db, ObjectMapper json, JdbcReviewAccess access,
            @Value("${be4.month.demo-as-of:}") String demoAsOf) {
        this.db = db;
        this.json = json;
        this.access = access;
        var zone = ZoneId.of("Asia/Seoul");
        this.signalClock = demoAsOf.isBlank() ? Clock.system(zone) : Clock.fixed(Instant.parse(demoAsOf), zone);
    }

    public List<MonthlySignalBatch.Signal> pending(int limit) {
        var signals=new ArrayList<MonthlySignalBatch.Signal>();
        var currentMonth = YearMonth.now(signalClock);
        var baselines=db.queryForList("SELECT id,family_id,scope_key,analysis_months,monthly_available_krw FROM finance_analyses WHERE is_initial_baseline=TRUE ORDER BY confirmed_at");
        for(var b:baselines) {
            UUID family=UUID.fromString(b.get("family_id").toString());String scope=b.get("scope_key").toString();
            boolean permitted=false;
            for(UUID user:access.currentApprovers(family,null)) {
                try {access.requireScope(user,family,scope);permitted=true;break;}
                catch(org.springframework.web.server.ResponseStatusException denied) {
                    if(denied.getStatusCode().value()!=403 && denied.getStatusCode().value()!=404) throw denied;
                } catch(com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure denied) {
                    if(denied.code()!=com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode.FORBIDDEN) throw denied;
                }
            }
            if(!permitted) continue;
            var months=json.readValue(b.get("analysis_months").toString(),String[].class);
            var baselineMonth=Arrays.stream(months).map(YearMonth::parse).max(Comparator.naturalOrder()).orElseThrow();
            var rows=db.queryForList("SELECT month_start,available_krw,confirmed_at FROM finance_monthly_values WHERE family_id=? AND scope_key=? AND status='CONFIRMED' AND month_start>? ORDER BY month_start",family.toString(),scope,baselineMonth.atDay(1));
            String revision=rows.stream().map(row->row.get("confirmed_at").toString()).max(String::compareTo).orElse("");
            for(var row:rows) {
                var month=YearMonth.from(((java.sql.Date)row.get("month_start")).toLocalDate());
                if(!month.isBefore(currentMonth)) continue;
                String key=family+":"+scope+":"+month+":"+row.get("confirmed_at")+":"+revision;
                if(db.queryForObject("SELECT COUNT(*) FROM be4_monthly_signal_receipts WHERE delivery_key=?",Integer.class,key)>0)continue;
                var baseline=new MonthlyCapacityDetector.Baseline(baselineMonth,((Number)b.get("monthly_available_krw")).longValue());
                signals.add(new MonthlySignalBatch.Signal(key,new ChangeNotificationService.ConfirmedMonth(family,scope,UUID.fromString(b.get("id").toString()),baseline,month,true)));
                if(signals.size()>=limit)return signals;
            }
        }
        return signals;
    }
    public MonthlyCapacityDetector.MonthlyValue read(MonthlySignalBatch.Signal signal,YearMonth month) {
        var rows=db.queryForList("SELECT available_krw,status FROM finance_monthly_values WHERE family_id=? AND scope_key=? AND month_start=?",signal.month().familyId().toString(),signal.month().scopeKey(),month.atDay(1));
        if(rows.isEmpty())return null;var row=rows.getFirst();
        return new MonthlyCapacityDetector.MonthlyValue(((Number)row.get("available_krw")).longValue(),"CONFIRMED".equals(row.get("status")));
    }
    public void acknowledge(String id){db.update("INSERT INTO be4_monthly_signal_receipts VALUES (?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE delivery_key=delivery_key",id);}
}
