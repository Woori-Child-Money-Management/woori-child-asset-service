package com.woori.localbackend;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

import com.woori.childasset.ChildAssetServiceApplication;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Access;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Draft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.DraftStore;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Outcome;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.StoredDraft;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.MockMyDataClient;
import com.woori.childasset.householdfinance.goal.ChildController;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;
import com.woori.childasset.householdfinance.goal.ChildService;
import com.woori.childasset.householdfinance.goal.InitialPlanController;
import com.woori.childasset.householdfinance.goal.InitialPlanService;
import com.woori.childasset.householdfinance.dashboard.DashboardController;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;

@TestConfiguration(proxyBeanMethods = false)
@Import({LocalFinanceMonthlyController.class, LocalGoalSimulationController.class})
public class LocalBackendApplication {
    private static final String DATABASE_EXCLUSIONS = String.join(",",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
            "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration");
    public static final UUID FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000001");
    public static final UUID NO_CONSENT_FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000002");
    public static final UUID TRANSFER_FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000003");
    private static final UUID NO_CHILDREN_FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000004");
    public static final String TOKEN = "be2-h01-demo";
    private static final UUID ACTOR = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID INVITED = UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final String INVITED_TOKEN = "be2-goal-invited-demo";
    private static final Duration DRAFT_TTL = Duration.ofMinutes(30);
    private static final String SUBJECT_A = "3c59f1ef-a656-586c-9d7e-7374aebdc9ef";
    private static final String SUBJECT_B = "9905b8b9-e228-5e85-b25d-497aa0bba9f9";
    private static final AccessSnapshot ACCESS = new AccessSnapshot("demo", 2, false,
            Set.of(SUBJECT_A, SUBJECT_B), Map.of());
    private static final AccessSnapshot TRANSFER_ACCESS = new AccessSnapshot("transfer-demo", 2, false,
            Set.of(LocalTransferFixture.LEFT.subjectKey(), LocalTransferFixture.RIGHT.subjectKey()), Map.of());
    private static final List<Grant> GRANTS = List.of(
            new Grant(SUBJECT_A, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-0")),
            new Grant(SUBJECT_B, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-1")),
            new Grant(SUBJECT_A, "MOCK_CARD", Sector.CARD, Set.of("DEMO-CARD")));
    private static final ChildSummary REGISTERED_CHILD = new ChildSummary(
            UUID.fromString("40000000-0000-0000-0000-000000000001"), "시연 자녀", LocalDate.of(2020, 5, 10));

    public static void main(String[] args) {
        String port = System.getenv().getOrDefault("LOCAL_BACKEND_PORT", "8080");
        SpringApplication.from(ChildAssetServiceApplication::main)
                .with(LocalBackendApplication.class)
                .run("--server.address=127.0.0.1", "--server.port=" + port,
                        "--spring.autoconfigure.exclude=" + DATABASE_EXCLUSIONS,
                        "--household-finance.analysis.enabled=true", "--household-finance.goal.enabled=true",
                        "--household-finance.dashboard.enabled=true");
    }

    @Bean
    Access financeAccess() {
        return new Access() {
            @Override
            public AccessSnapshot requireStart(UUID actor, UUID family) {
                return requireDraftRead(actor, family);
            }

            @Override
            public AccessSnapshot requireDraftRead(UUID actor, UUID family) {
                if (!ACTOR.equals(actor)) {
                    throw new AnalysisFailure(FailureCode.FORBIDDEN);
                }
                if (usesTransferFixture(family)) {
                    return TRANSFER_ACCESS;
                }
                if (FAMILY.equals(family) || NO_CONSENT_FAMILY.equals(family)) {
                    return ACCESS;
                }
                throw new AnalysisFailure(FailureCode.FORBIDDEN);
            }

            @Override
            public Set<Grant> requireTransactionRead(UUID actor, UUID family) {
                requireDraftRead(actor, family);
                if (usesTransferFixture(family)) {
                    return LocalTransferFixture.GRANTS;
                }
                return FAMILY.equals(family) ? Set.copyOf(GRANTS) : Set.of();
            }

            @Override
            public AccessSnapshot requireTransferRelease(UUID actor, UUID family) {
                return requireDraftRead(actor, family);
            }

            @Override
            public AccessSnapshot requireConfirm(UUID actor, UUID family) {
                return requireDraftRead(actor, family);
            }

            @Override
            public Set<Grant> requireConfirmedRead(UUID actor, UUID family) {
                if (INVITED.equals(actor) && usesTransferFixture(family)) {
                    return LocalTransferFixture.GRANTS;
                }
                return requireTransactionRead(actor, family);
            }
        };
    }

    @Bean
    InMemoryGoals localGoals() {
        return new InMemoryGoals(TRANSFER_FAMILY, REGISTERED_CHILD);
    }

    @Bean
    ChildService.ChildReadAccess familyReadAccess(Access access) {
        return (actor, family) -> {
            if (INVITED.equals(actor) && usesTransferFixture(family)) {
                return true;
            }
            access.requireDraftRead(actor, family);
            return true;
        };
    }

    @Bean
    ChildService childService(ChildService.ChildReadAccess access, FinanceAnalysisService finance, InMemoryGoals goals) {
        return new ChildService(access, finance, goals);
    }

    @Bean
    DashboardQueryService dashboardQueryService(ChildService.ChildReadAccess access, FinanceAnalysisService finance,
                                                InMemoryGoals goals) {
        return new DashboardQueryService(access::allowed, finance, goals, goals::findCurrentPortfolio,
                (actor, family) -> Optional.empty(), Clock.system(ZoneId.of("Asia/Seoul")));
    }

    @Bean
    InitialPlanService initialPlanService(Access access, FinanceAnalysisService finance, InMemoryGoals goals) {
        return new InitialPlanService((actor, family, action) -> {
            if (TRANSFER_FAMILY.equals(family) && (ACTOR.equals(actor) || INVITED.equals(actor))) {
                return new InitialPlanService.FamilyAccess(ACTOR, Set.of(ACTOR, INVITED));
            }
            if (INVITED.equals(actor)) {
                return null;
            }
            access.requireDraftRead(actor, family);
            return new InitialPlanService.FamilyAccess(ACTOR, Set.of(ACTOR));
        }, finance, goals, goals, goals, Clock.system(ZoneId.of("Asia/Seoul")));
    }

    private static boolean usesTransferFixture(UUID family) {
        return TRANSFER_FAMILY.equals(family) || NO_CHILDREN_FAMILY.equals(family);
    }

    @Bean
    InMemoryConfirmations localConfirmations() {
        return new InMemoryConfirmations();
    }

    @Bean
    FinanceMonthlyQueryService financeMonthlyQueryService(InMemoryConfirmations store,
            @Value("${mock.analysis.instant:2026-04-01T01:00:00Z}") Instant instant) {
        return new FinanceMonthlyQueryService(store,
                (family, scopeKey) -> FAMILY.equals(family) || usesTransferFixture(family),
                Clock.fixed(instant, ZoneId.of("Asia/Seoul")));
    }

    @Bean
    FinanceAnalysisService financeAnalysisService(Access access, InMemoryConfirmations store,
            @Value("${mock.mydata.base-url:http://127.0.0.1:8081}") URI mockServer,
            @Value("${mock.analysis.instant:2026-04-01T01:00:00Z}") Instant instant) {
        var clock = Clock.fixed(instant, ZoneId.of("Asia/Seoul"));
        var collector = new FinanceCollectionService((actor, family, from, to) ->
                FAMILY.equals(family) && ACTOR.equals(actor) ? GRANTS : List.of(), new MockMyDataClient(mockServer), clock);
        var wallClock = Clock.systemUTC();
        return new FinanceAnalysisService((actor, family) -> usesTransferFixture(family)
                ? LocalTransferFixture.collect(family, clock) : collector.collect(actor, family),
                access, inMemoryDrafts(wallClock), store, wallClock);
    }

    static DraftStore inMemoryDrafts(Clock clock) {
        record Replay(AccessSnapshot access, Outcome result, Instant expiresAt) {}
        record DraftKey(UUID familyId, UUID analysisId) {}
        var entries = new ConcurrentHashMap<RequestKey, Replay>();
        var drafts = new ConcurrentHashMap<DraftKey, Replay>();
        return new DraftStore() {
            @Override
            public Outcome getOrCreate(RequestKey key, AccessSnapshot access, boolean emptyBody,
                                       Supplier<Outcome> create) {
                var replay = entries.compute(key, (ignored, existing) -> {
                    if (!emptyBody) {
                        throw new AnalysisFailure(existing == null
                                ? FailureCode.INVALID_INPUT : FailureCode.IDEMPOTENCY_CONFLICT);
                    }
                    if (existing != null) {
                        if (!existing.access().equals(access)) {
                            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
                        }
                        requireFresh(existing);
                        return existing;
                    }
                    var saved = new Replay(access, create.get(), clock.instant().plus(DRAFT_TTL));
                    if (saved.result() instanceof Draft draft) {
                        drafts.put(new DraftKey(key.familyId(), draft.analysis().analysisId()), saved);
                    }
                    return saved;
                });
                if (replay.result() instanceof Draft draft) {
                    return drafts.get(new DraftKey(key.familyId(), draft.analysis().analysisId())).result();
                }
                return replay.result();
            }

            @Override
            public Optional<StoredDraft> find(UUID familyId, UUID analysisId) {
                var replay = drafts.get(new DraftKey(familyId, analysisId));
                if (replay == null) {
                    return Optional.empty();
                }
                requireFresh(replay);
                return Optional.of(new StoredDraft(((Draft) replay.result()).analysis(), replay.access().version(),
                        replay.expiresAt()));
            }

            @Override
            public AnalysisDraft update(UUID familyId, UUID analysisId, Function<StoredDraft, AnalysisDraft> change) {
                var replay = drafts.compute(new DraftKey(familyId, analysisId), (ignored, current) -> {
                    if (current == null) {
                        throw new AnalysisFailure(FailureCode.NOT_FOUND);
                    }
                    requireFresh(current);
                    var stored = new StoredDraft(((Draft) current.result()).analysis(), current.access().version(),
                            current.expiresAt());
                    var edited = change.apply(stored);
                    requireFresh(current);
                    return new Replay(current.access(), new Draft(edited), current.expiresAt());
                });
                return ((Draft) replay.result()).analysis();
            }

            @Override
            public Stored withCurrent(UUID familyId, UUID analysisId, Function<StoredDraft, Stored> operation) {
                var result = new AtomicReference<Stored>();
                drafts.compute(new DraftKey(familyId, analysisId), (ignored, current) -> {
                    if (current == null) {
                        throw new AnalysisFailure(FailureCode.NOT_FOUND);
                    }
                    requireFresh(current);
                    result.set(operation.apply(new StoredDraft(((Draft) current.result()).analysis(),
                            current.access().version(), current.expiresAt())));
                    return current;
                });
                return result.get();
            }

            private void requireFresh(Replay replay) {
                if (!clock.instant().isBefore(replay.expiresAt())) {
                    throw new AnalysisFailure(FailureCode.DRAFT_EXPIRED);
                }
            }
        };
    }

    @Bean
    @Order(0)
    SecurityFilterChain demoSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher(FinanceAnalysisController.PATH, FinanceAnalysisController.DRAFT_PATH,
                        FinanceAnalysisController.TRANSACTIONS_PATH, FinanceAnalysisController.TRANSFER_RELEASE_PATH,
                        FinanceAnalysisController.CONFIRM_PATH, FinanceAnalysisController.LATEST_CONFIRMED_PATH,
                        LocalFinanceMonthlyController.PATH, ChildController.PATH, InitialPlanController.PATH,
                        InitialPlanController.DRAFT_PATH, InitialPlanController.CONFIRM_PATH,
                        LocalGoalSimulationController.PATH, InitialPlanController.ACTIVE_GOAL_PATH,
                        InitialPlanController.GOAL_PATH, DashboardController.PATH, DashboardController.DETAIL_PATH)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, FinanceAnalysisController.DRAFT_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, FinanceAnalysisController.TRANSACTIONS_PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.TRANSFER_RELEASE_PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.CONFIRM_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, FinanceAnalysisController.LATEST_CONFIRMED_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, LocalFinanceMonthlyController.PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, ChildController.PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, InitialPlanController.PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, InitialPlanController.DRAFT_PATH).authenticated()
                        .requestMatchers(HttpMethod.PATCH, InitialPlanController.DRAFT_PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, InitialPlanController.CONFIRM_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, LocalGoalSimulationController.PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, InitialPlanController.ACTIVE_GOAL_PATH).authenticated()
                        .requestMatchers(HttpMethod.DELETE, InitialPlanController.GOAL_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, DashboardController.PATH, DashboardController.DETAIL_PATH).authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    JwtDecoder demoJwtDecoder() {
        return token -> {
            UUID actor = switch (token) {
                case TOKEN -> ACTOR;
                case INVITED_TOKEN -> INVITED;
                default -> throw new BadJwtException("Unknown demo bearer token");
            };
            return Jwt.withTokenValue(token).header("alg", "none").subject(actor.toString()).build();
        };
    }
}
