package com.woori.childasset.portfolio.adjustment.application;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository.*;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.*;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.planreview.integration.JdbcReviewAccess;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;

/** BE3 calculation/storage adapter for the local NOT_STARTED portfolio; never models an executed contract. */
@Service
@Profile("local")
public class ExistingPlanReviewService implements Planning {
    private final PlanRepository plans;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ProductForecastCalculator calculator;
    private final JdbcReviewAccess access;
    private final Clock clock;
    private final com.woori.childasset.portfolio.product.application.ProductCatalogQuery catalog;
    private final com.woori.childasset.portfolio.product.application.ProductConditionResolver resolver;
    public ExistingPlanReviewService(PlanRepository plans, JdbcTemplate db, ObjectMapper json, ProductForecastCalculator calculator, JdbcReviewAccess access, Clock clock, com.woori.childasset.portfolio.product.application.ProductCatalogQuery catalog, com.woori.childasset.portfolio.product.application.ProductConditionResolver resolver) {
        this.plans=plans;this.db=db;this.json=json;this.calculator=calculator;this.access=access;this.clock=clock;this.catalog=catalog;this.resolver=resolver;
    }
    private ResponseStatusException conflict(String text) { return new ResponseStatusException(HttpStatus.CONFLICT,text); }
    public Plan current(UUID family, UUID child) {
        var rows=db.queryForList("""
            SELECT p.id plan_id,g.id goal_id,g.target_date,g.target_amount_krw,r.revision_no,r.monthly_contribution_krw
            FROM children c JOIN goals g ON g.child_id=c.id AND g.status='ACTIVE'
            JOIN plans p ON p.goal_id=g.id JOIN plan_revisions r ON r.plan_id=p.id AND r.is_current=TRUE
            WHERE c.family_id=? AND c.id=?
            """,family.toString(),child.toString());
        if(rows.size()!=1) throw conflict("활성 목표와 확정 계획이 필요해요.");
        var row=rows.getFirst();
        String analysis=latest(family,UUID.fromString(row.get("goal_id").toString()));
        return new Plan(child,UUID.fromString(row.get("goal_id").toString()),UUID.fromString(row.get("plan_id").toString()),
            ((Number)row.get("revision_no")).intValue(),((java.sql.Date)row.get("target_date")).toLocalDate(),
            ((Number)row.get("target_amount_krw")).longValue(),((Number)row.get("monthly_contribution_krw")).longValue(),analysis);
    }
    private String latest(UUID family, UUID goal) {
        return db.queryForObject("""
            SELECT a.id FROM finance_analyses a WHERE a.family_id=? AND a.scope_key=(
              SELECT original.scope_key FROM plans p JOIN plan_revisions r ON r.plan_id=p.id AND r.is_current=TRUE
              JOIN plan_simulations s ON s.id=r.simulation_id JOIN recommendation_runs run ON run.id=s.run_id
              JOIN finance_analyses original ON original.id=run.confirmed_analysis_id WHERE p.goal_id=?)
            ORDER BY a.confirmed_at DESC,a.id DESC LIMIT 1
            """,String.class,family.toString(),goal.toString());
    }
    private Simulation simulation(Plan plan) {
        var id=db.queryForObject("SELECT simulation_id FROM plan_revisions WHERE plan_id=? AND revision_no=?",String.class,plan.planId().toString(),plan.revisionNo());
        return plans.findSimulation(UUID.fromString(id)).orElseThrow(()->conflict("계산 스냅샷이 없어요."));
    }
    private Map<String,SimulationItem> items(Plan plan) {
        var rows=db.queryForList("SELECT id,option_snapshot,item_status FROM plan_revision_items WHERE plan_id=? AND revision_no=?",plan.planId().toString(),plan.revisionNo());
        Map<String,SimulationItem> items=new TreeMap<>();
        for(var row:rows) {
            if(!"PLANNED".equals(row.get("item_status"))) throw conflict("실제 실행된 계약은 이 시연 경로에서 조정할 수 없어요.");
            var item=json.readValue(row.get("option_snapshot").toString(),SimulationItem.class);
            items.put(row.get("id").toString(),item);
        }
        return items;
    }
    private long minimum(SimulationItem item) {
        if (item.forecast().assetClass() == AssetClass.INSURANCE) return item.forecast().monthlyAmountKrw();
        Object min=item.conditions().value("min_monthly_krw");
        return min instanceof Number n ? n.longValue() : item.forecast().assetClass()==AssetClass.CASH ? 0 : item.forecast().monthlyAmountKrw();
    }
    private Item reviewItem(String id, SimulationItem item, Plan plan) {
        var forecast = item.forecast();
        Object unit = item.conditions().value("monthly_change_step_krw");
        // 기존 시연 카탈로그의 일반 상품은 원 단위로 납입액을 조정한다.
        long step = forecast.assetClass() == AssetClass.INSURANCE ? 0
                : unit instanceof Number number ? number.longValue() : 1;
        if (step < 0) throw conflict("상품 납입 변경 단위를 확인해 주세요.");
        return new Item(id, forecast.monthlyAmountKrw(), minimum(item), step,
                !forecast.receiptDate().isAfter(plan.goalDate()),
                "미실행 시연 계획 · 기존 상품/옵션과 납입기간 유지 · " + forecast.catalogKey(),
                forecast.assetClass().name());
    }

    private InitialProfile initialProfile(Plan plan) {
        return db.query("""
                SELECT profile.investor_type, profile.preference_type,
                       JSON_EXTRACT(run.allocation_snapshot, '$.initial.targetWeightsPercent') AS weights
                FROM plan_revisions revision
                JOIN plan_simulations simulation ON simulation.id = revision.simulation_id
                JOIN recommendation_runs run ON run.id = simulation.run_id
                JOIN risk_preferences profile ON profile.id = run.risk_preference_id
                WHERE revision.plan_id = ? AND revision.revision_no = 1
                """, (row, index) -> {
                    String weights = row.getString("weights");
                    if (weights == null) throw conflict("최초 추천 비율을 확인해 주세요.");
                    return new InitialProfile(row.getString("investor_type"), row.getString("preference_type"),
                            json.readValue(weights, new tools.jackson.core.type.TypeReference<Map<String, Integer>>() {}));
                }, plan.planId().toString()).stream().findFirst()
                .orElseThrow(() -> conflict("최초 추천에 사용한 설문 결과를 확인해 주세요."));
    }

    public Conditions conditions(Plan plan) {
        var source = items(plan);
        var simulation = simulation(plan);
        requireUnchangedTerms(simulation, source);
        return new Conditions(source.entrySet().stream()
                .map(entry -> reviewItem(entry.getKey(), entry.getValue(), plan)).toList(),
                simulation.input().target().remainingMonths(), initialProfile(plan));
    }
    public Optional<Compared> compare(Plan plan, Map<String,Long> changes) { return evaluate(plan,changes,false); }
    public Optional<Compared> compareEdited(Plan plan, Map<String,Long> changes) { return evaluate(plan,changes,true); }
    private Optional<Compared> evaluate(Plan plan, Map<String,Long> changes, boolean edited) {
        var current=current(plans.findGoal(plan.goalId()).orElseThrow().familyId(),plan.childId());
        if(current.revisionNo()!=plan.revisionNo() || !current.financeVersion().equals(plan.financeVersion())) throw conflict("계획 또는 재무 기준이 변경됐어요.");
        var source=items(plan); var original=simulation(plan);
        requireUnchangedTerms(original,source);
        if(changes==null || changes.isEmpty() || !source.keySet().containsAll(changes.keySet())) return Optional.empty();
        Map<String,Long> before=new TreeMap<>(),after=new TreeMap<>();
        Map<UUID,SimulationItem> adjusted=new LinkedHashMap<>();
        long sum=0,expected=0,previous=0,pessimistic=0,optimistic=0;
        for(var e:source.entrySet()) {
            var old=e.getValue();var f=old.forecast();long value=changes.getOrDefault(e.getKey(),f.monthlyAmountKrw());
            var condition = reviewItem(e.getKey(), old, plan);
            if (value < condition.minimumKrw() || value > condition.currentKrw()) return Optional.empty();
            long cut = condition.currentKrw() - value;
            if (cut != 0 && (condition.stepKrw() == 0 || cut % condition.stepKrw() != 0))
                return Optional.empty();
            before.put(e.getKey(),f.monthlyAmountKrw());after.put(e.getKey(),value);sum=Math.addExact(sum,value);
            if (f.assetClass() == AssetClass.INSURANCE) {
                expected = Math.addExact(expected, f.expectedReceiptKrw());
                previous = Math.addExact(previous, f.expectedReceiptKrw());
                pessimistic = Math.addExact(pessimistic, f.scenarios().pessimistic());
                optimistic = Math.addExact(optimistic, f.scenarios().optimistic());
                adjusted.put(optionId(original, old), old);
                continue;
            }
            var outcome=calculator.calculate(new ProductForecastCalculator.Input(optionId(original,old),
                f.assetClass(),value,original.input().businessDate(),plan.goalDate(),old.input().paymentMonths(),old.conditions(),old.refundQuote()));
            var prior=calculator.calculate(new ProductForecastCalculator.Input(optionId(original,old),f.assetClass(),f.monthlyAmountKrw(),original.input().businessDate(),plan.goalDate(),old.input().paymentMonths(),old.conditions(),old.refundQuote()));
            if(!(outcome instanceof Forecast next) || !(prior instanceof Forecast priorForecast)) return Optional.empty();
            expected=Math.addExact(expected,next.baseNetKrw());previous=Math.addExact(previous,priorForecast.baseNetKrw());
            pessimistic=Math.addExact(pessimistic,next.pessimisticNetKrw());optimistic=Math.addExact(optimistic,next.optimisticNetKrw());
            var input=new PortfolioAdjustmentRequest.Item(f.productId(),f.optionCode(),value,f.paymentMonths(),true);
            var forecast=new ForecastItem(f.productId(),f.catalogKey(),f.optionCode(),f.assetClass(),f.paymentMode(),value,f.paymentMonths(),next.availableOn(),next.principalKrw(),next.baseNetKrw(),
                new ScenarioAmounts(next.pessimisticNetKrw(),next.baseNetKrw(),next.optimisticNetKrw()),f.productMetrics(),f.productScore(),f.assumptionRefs(),f.forecastBasis(),f.dataMode());
            adjusted.put(optionId(original,old),new SimulationItem(input,old.conditions(),forecast,next.calculationVersion(),old.refundQuote()));
        }
        long existing=before.values().stream().mapToLong(Long::longValue).sum();
        if(sum>=existing || (!edited && sum!=plan.budgetKrw())) return Optional.empty();
        UUID id=UUID.randomUUID();
        var row=new LinkedHashMap<>(db.queryForMap("SELECT * FROM plan_simulations WHERE id=?",original.id().toString()));
        row.put("id",id.toString());row.put("calculation_type","DECREASE");row.put("base_plan_id",plan.planId().toString());row.put("base_revision_no",plan.revisionNo());
        row.put("budget_krw",sum);row.put("allocated_krw",sum);row.put("unallocated_krw",0);row.put("expected_amount_krw",expected);row.put("shortfall_krw",Math.max(0,plan.targetKrw()-expected));
        row.put("allocation_snapshot",json.writeValueAsString(new SimulationAllocation(Map.of(),adjusted)));
        row.put("scenario_snapshot",json.writeValueAsString(new ScenarioAmounts(pessimistic,expected,optimistic)));
        row.put("created_at",java.sql.Timestamp.from(clock.instant()));row.put("valid_until",java.sql.Timestamp.from(clock.instant().plusSeconds(72*3600)));
        var input=original.input();
        row.put("input_snapshot",json.writeValueAsString(new SimulationInput(input.target(),input.policy(),new RequestMode(input.request().mode(),input.request().runId(),input.request().sourceCandidateId(),sum,(long)plan.revisionNo(),adjusted.values().stream().map(SimulationItem::input).toList()),input.draftKey(),UUID.fromString(plan.financeVersion()),input.businessDate(),null)));
        String columns=String.join(",",row.keySet().stream().map(k->"`"+k+"`").toList());
        db.update("INSERT INTO plan_simulations ("+columns+") VALUES ("+String.join(",",Collections.nCopies(row.size(),"?"))+")",row.values().toArray());
        return Optional.of(new Compared(id,before,after,new Projection(existing,previous,Math.max(0,plan.targetKrw()-previous)),new Projection(sum,expected,Math.max(0,plan.targetKrw()-expected)),0));
    }
    private void requireUnchangedTerms(Simulation original, Map<String,SimulationItem> source) {
        for(var item:source.values()) {
            // Insurance is carried forward from the confirmed snapshot without changing its contract.
            if (item.forecast().assetClass() == AssetClass.INSURANCE) continue;
            var product=catalog.findForDemoReview(item.forecast().productId()).orElseThrow(()->conflict("상품 정보를 다시 확인해 주세요."));
            var option=product.options().stream().filter(o->o.optionId().equals(optionId(original,item))).findFirst().orElseThrow(()->conflict("상품 옵션이 변경됐어요."));
            var current=resolver.resolve(product,option,com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.DEMO,original.input().businessDate());
            if(!"ACTIVE".equals(product.status()) || !"ACTIVE".equals(option.status()) || !original.catalogVersion().equals(product.catalogVersion()) || !json.readTree(json.writeValueAsString(current)).equals(json.readTree(json.writeValueAsString(item.conditions()))))
                throw conflict("상품 조건이 변경됐어요. 최신 조건으로 계획을 다시 검토해 주세요.");
        }
    }
    private UUID optionId(Simulation original, SimulationItem item) {
        return original.allocation().items().entrySet().stream().filter(e->e.getValue().input().productId().equals(item.input().productId()) && e.getValue().input().optionCode().equals(item.input().optionCode())).map(Map.Entry::getKey).findFirst().orElseThrow();
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public int apply(UUID family, Plan expected, Compared option, Set<UUID> guardians) {
        plans.lockFamily(family);
        if(!current(family,expected.childId()).equals(expected)) throw conflict("기준 계획이 변경됐어요.");
        if (guardians.size() != 1) throw conflict("모임장의 확정이 필요해요.");
        for(UUID actor:guardians) {
            access.requirePlanOwner(actor, family);
            access.requireChild(actor,family,expected.childId(),true);
            String scope=db.queryForObject("SELECT scope_key FROM finance_analyses WHERE id=?",String.class,expected.financeVersion());
            access.requireScope(actor,family,scope);
        }
        requireUnchangedTerms(simulation(expected),items(expected));
        var goal=plans.findGoal(expected.goalId()).orElseThrow();
        var sim=plans.findSimulation(option.simulationId()).orElseThrow();
        long available=db.queryForObject("SELECT monthly_available_krw FROM finance_analyses WHERE id=?",Long.class,expected.financeVersion());
        long others=plans.otherMonthlyPayments(goal);
        if(!goal.active() || goal.targetAmountKrw()!=expected.targetKrw() || !goal.targetDate().equals(expected.goalDate()) || !goal.familyId().equals(family) || !sim.basePlanId().equals(expected.planId()) || sim.baseRevision()!=expected.revisionNo()
            || !sim.confirmable() || !clock.instant().isBefore(sim.validUntil()) || sim.allocatedKrw()>expected.budgetKrw() || sim.allocatedKrw()>available-others
            || !Objects.equals(sim.expectedAmountKrw(),option.proposed().expectedKrw())) throw conflict("최신 목표·계획·가구 예산 조건을 다시 확인해 주세요.");
        plans.save(goal,new PlanWrite(expected.planId(),expected.revisionNo(),guardians.iterator().next(),option.simulationId(),option.simulationId().toString(),clock.instant()),sim,
            Map.of("analysisId",expected.financeVersion(),"availableKrw",available,"otherMonthlyPaymentsKrw",others));
        return expected.revisionNo()+1;
    }
}
