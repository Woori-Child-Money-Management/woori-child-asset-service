package com.woori.childasset.portfolio.context.application;

import com.woori.childasset.portfolio.context.persistence.RiskPreferenceEntity;
import com.woori.childasset.portfolio.context.persistence.RiskPreferenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.woori.childasset.portfolio.context.application.ContextException.Code.DATA_CONFLICT;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.FORBIDDEN;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.PROFILE_INCOMPLETE;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.BALANCED_UNKNOWN;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.FINAL;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.INCOMPLETE;

@Service
public class InvestmentProfileService {

    private final RiskPreferenceRepository repository;
    private final ObjectMapper json;

    public InvestmentProfileService(RiskPreferenceRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Optional<InvestmentProfile> findLatest(UUID userId) {
        if (userId == null) {
            throw ContextException.unauthenticated();
        }
        return repository.findLatest(userId).map(this::toProfile);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvestmentProfile save(UUID userId, ProfileInput input) {
        if (userId == null) {
            throw ContextException.unauthenticated();
        }
        validate(input);
        if (!repository.lockActiveUser(userId)) {
            throw new ContextException(FORBIDDEN, null);
        }

        int previous = repository.findLatest(userId).map(RiskPreferenceEntity::getRevisionNo).orElse(0);
        if (previous == Integer.MAX_VALUE || previous < 0) {
            throw new ContextException(DATA_CONFLICT, "profileVersion");
        }
        Short score = input.incomeStabilityScore() == null ? null : input.incomeStabilityScore().shortValue();
        String preferences = json.writeValueAsString(Map.of("preferenceAssessment", input.preferenceAssessment().name()));
        var row = new RiskPreferenceEntity(UUID.randomUUID().toString(), userId.toString(), previous + 1,
                input.investmentType().name(), preferences,
                LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC),
                score, input.preferenceType().name());
        repository.insert(row);
        return toProfile(row);
    }

    private void validate(ProfileInput input) {
        if (input == null || input.investmentType() == null) {
            throw ContextException.invalid("investmentType");
        }
        if (input.preferenceType() == null) {
            throw ContextException.invalid("preferenceType");
        }
        if (input.preferenceAssessment() == null || input.preferenceAssessment() == INCOMPLETE) {
            throw new ContextException(PROFILE_INCOMPLETE, "preferenceAssessment");
        }
        if (input.preferenceAssessment() == BALANCED_UNKNOWN
                && input.preferenceType() != ProfileInput.PreferenceType.BALANCED) {
            throw ContextException.invalid("preferenceAssessment");
        }
        Integer score = input.incomeStabilityScore();
        if (score != null && (score < 0 || score > 4)) {
            throw ContextException.invalid("incomeStabilityScore");
        }
    }

    private InvestmentProfile toProfile(RiskPreferenceEntity row) {
        var type = enumValue(ProfileInput.InvestmentType.class, row.getInvestorType(), "investmentType");
        var preference = enumValue(ProfileInput.PreferenceType.class, row.getPreferenceType(), "preferenceType");
        var assessment = assessment(row.getPreferences());
        if (assessment == BALANCED_UNKNOWN && preference != ProfileInput.PreferenceType.BALANCED) {
            throw new ContextException(DATA_CONFLICT, "preferenceAssessment");
        }
        Short rawScore = row.getIncomeStabilityScore();
        Integer score = rawScore == null || rawScore < 0 || rawScore > 4 ? null : rawScore.intValue();
        return new InvestmentProfile(UUID.fromString(row.getId()), row.getRevisionNo(), type, preference, score,
                assessment, row.getCreatedAt().toInstant(ZoneOffset.UTC));
    }

    private ProfileInput.PreferenceAssessment assessment(String preferences) {
        try {
            var metadata = json.readTree(preferences);
            if (!metadata.isObject()) {
                throw new ContextException(DATA_CONFLICT, "preferenceAssessment");
            }
            var assessment = metadata.get("preferenceAssessment");
            if (assessment == null || assessment.isNull()) {
                return FINAL;
            }
            return enumValue(ProfileInput.PreferenceAssessment.class, assessment.asString(), "preferenceAssessment");
        } catch (JacksonException e) {
            throw new ContextException(DATA_CONFLICT, "preferenceAssessment");
        }
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value, String field) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw new ContextException(DATA_CONFLICT, field);
        }
    }
}
