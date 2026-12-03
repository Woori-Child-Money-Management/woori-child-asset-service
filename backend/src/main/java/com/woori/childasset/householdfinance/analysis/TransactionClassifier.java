package com.woori.childasset.householdfinance.analysis;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.GroupMembership;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewGroup;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ReviewItem;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Entry;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Mark;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Source;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.SourceRef;

final class TransactionClassifier {
    private static final List<String> INCOME = List.of("급여", "월급", "봉급", "사업소득", "용역비",
            "국민연금", "퇴직연금", "공무원연금");
    private static final List<String> EXPENSE = List.of("정기결제", "인터넷요금", "전기요금", "수도요금",
            "대출상환", "대출이자", "임대료", "관리비", "보험료", "통신비", "도시가스", "학원비", "수강료",
            "원리금", "구독료", "주거비", "월세", "NETFLIX");
    private static final Pattern MONTH_INFO = Pattern.compile("(?:(?:19|20)\\d{2}\\s*년\\s*)?(?:1[0-2]|0?[1-9])\\s*월");
    private static final Pattern COMPANY = Pattern.compile("\\(주\\)|주식회사|\\(유\\)");

    private record Origin(String subject, Source source, Category category, String name) {}
    private record Candidate(Entry entry, Origin origin, boolean keyword, Mark mark) {}
    private record GroupKey(Origin origin, SourceRef individual, Mark mark) {}
    record Review(List<ReviewGroup> groups, List<GroupMembership> memberships, List<String> warnings) {}

    Review classify(List<Entry> entries, Set<String> visibleLabels) {
        var occurrence = new HashMap<Origin, Set<YearMonth>>();
        var candidates = new ArrayList<Candidate>();
        for (Entry entry : entries) {
            var keywords = entry.category() == Category.INCOME ? INCOME : EXPENSE;
            String text = entry.text();
            boolean keyword = contains(text, keywords);
            Mark priority = entry.mark() != null ? entry.mark() : prioritize(entry);
            String label = originName(text, keywords);
            Origin origin = label.isBlank() ? null : new Origin(entry.source().subject(), entry.source().source(),
                    entry.category(), label);
            candidates.add(new Candidate(entry, origin, keyword, priority));
            if (priority == null && origin != null) {
                occurrence.computeIfAbsent(origin, ignored -> new HashSet<>()).add(entry.month());
            }
        }

        Map<GroupKey, List<Entry>> grouped = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            boolean repeated = occurrence.getOrDefault(candidate.origin(), Set.of()).size() >= 2;
            Mark mark = candidate.mark() == null ? automatic(candidate, repeated) : candidate.mark();
            SourceRef individual = candidate.origin() == null ? candidate.entry().source() : null;
            grouped.computeIfAbsent(new GroupKey(candidate.origin(), individual, mark), ignored -> new ArrayList<>())
                    .add(candidate.entry());
        }

        var groups = new ArrayList<ReviewGroup>();
        var memberships = new ArrayList<GroupMembership>();
        var warnings = new LinkedHashSet<String>();
        grouped.forEach((group, items) -> {
            var first = items.getFirst();
            var mark = group.mark();
            boolean visible = visibleLabels.contains(first.source().subject());
            String label = visible && group.origin() != null ? group.origin().name() : defaultLabel(first.category());
            if (visible && group.origin() == null && !first.text().isBlank()) {
                label = first.text();
            }
            Long total = visible && !"FOREIGN_CURRENCY".equals(mark.reason())
                    && items.stream().allMatch(item -> item.amount() != null)
                    ? items.stream().map(Entry::amount).reduce(0L, Math::addExact) : null;
            UUID id = UUID.randomUUID();
            groups.add(new ReviewGroup(id, first.category(), label, mark.classification(), mark.mode(),
                    List.of(mark.reason()), items.size(), total, mark.transferId()));
            memberships.add(new GroupMembership(id,
                    items.stream().map(item -> new ReviewItem(UUID.randomUUID(), item.source())).toList()));
            if (Set.of("FOREIGN_CURRENCY", "DATA_CONFLICT", "UNLINKED_ADJUSTMENT",
                    "DUPLICATE_SUSPECTED").contains(mark.reason())) {
                warnings.add(mark.reason());
            }
        });
        return new Review(List.copyOf(groups), List.copyOf(memberships), List.copyOf(warnings));
    }

    private static Mark prioritize(Entry entry) {
        String text = entry.text().replace(" ", "");
        if (entry.category() == Category.INCOME) {
            if (contains(text, List.of("대출실행", "대출금입금", "환불", "결제취소", "예금만기", "적금해지"))) {
                return Mark.locked("NON_INCOME");
            }
            if (contains(text, List.of("상여금", "성과급", "보너스", "예금이자", "배당금"))) {
                return excluded("IRREGULAR_INCOME");
            }
            if (text.contains("정부지원금")) {
                return Mark.review("GOVERNMENT_SUPPORT", DecisionMode.INCLUDE_OR_EXCLUDE);
            }
        } else {
            if (contains(text, List.of("적금", "투자금", "펀드납입"))) {
                return Mark.review("SAVING_OR_INVESTMENT", DecisionMode.INCLUDE_OR_EXCLUDE);
            }
            if (!entry.installment() && contains(text, List.of("식비", "쇼핑", "교통비"))) {
                return excluded("VARIABLE_EXPENSE");
            }
        }
        return null;
    }

    private static Mark automatic(Candidate candidate, boolean repeated) {
        if (candidate.entry().installment()) {
            return included("CARD_INSTALLMENT");
        }
        if (candidate.origin() == null) {
            return Mark.review("UNKNOWN_ORIGIN", DecisionMode.INCLUDE_OR_EXCLUDE);
        }
        if (candidate.keyword() && repeated) {
            return included("RECURRING_KEYWORD");
        }
        if (candidate.keyword() || repeated) {
            return Mark.review("PARTIAL_MATCH", DecisionMode.INCLUDE_OR_EXCLUDE);
        }
        return excluded("NO_RECURRING_MATCH");
    }

    private static String originName(String text, List<String> keywords) {
        String source = COMPANY.matcher(MONTH_INFO.matcher(text).replaceAll(" ")).replaceAll(" ");
        for (String keyword : keywords) {
            // A merchant name is usable as its own source.
            if (!"NETFLIX".equals(keyword)) {
                source = source.replace(keyword, " ");
            }
        }
        return TransactionPreprocessor.normalize(source.replaceAll("[()·:/_-]", " "));
    }

    private static boolean contains(String text, List<String> terms) {
        return terms.stream().anyMatch(text::contains);
    }

    private static Mark included(String reason) {
        return new Mark(Classification.INCLUDED, DecisionMode.INCLUDE_OR_EXCLUDE, reason, null);
    }

    private static Mark excluded(String reason) {
        return new Mark(Classification.EXCLUDED, DecisionMode.INCLUDE_OR_EXCLUDE, reason, null);
    }

    private static String defaultLabel(Category category) {
        return Objects.requireNonNull(category) == Category.INCOME ? "소득 항목" : "지출 항목";
    }
}
