package com.woori.childasset.planreview.adjustment;

import com.woori.childasset.planreview.adjustment.ChatIntent.Action;
import com.woori.childasset.planreview.adjustment.ChatIntent.Preference;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모델을 쓸 수 없을 때의 규칙 기반 해석. 금액 표기("30만", "35만 5천원", "300,000원")와
 * 줄이기·유지 의도, 펀드·비율 선호만 읽는다. 모델 해석의 금액 확인에도 쓴다.
 */
public final class ChatRules {
    private static final Pattern MAN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*만(?:\\s*(\\d+)\\s*천)?");
    private static final Pattern CHEON = Pattern.compile("(\\d+)\\s*천");
    private static final Pattern WON = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d{4,})\\s*원?");
    private static final Pattern REDUCE_BY = Pattern.compile("만큼|씩|더\\s*줄|덜\\s*넣|덜\\s*내|빼(?!고)");
    private static final Pattern REDUCE = Pattern.compile("줄|낮|감액|덜|부담");
    private static final Pattern KEEP = Pattern.compile("유지|그대로|지금\\s*대로|이대로|안\\s*바꿀|안\\s*바꿔|바꾸지\\s*않|안\\s*줄|괜찮");
    private static final Pattern FUND = Pattern.compile("펀드|수익|투자|주식|채권|코스피|KOSPI");
    private static final Pattern EQUITY = Pattern.compile("주식|코스피|KOSPI|인덱스");
    private static final Pattern BOND = Pattern.compile("채권");
    private static final Pattern RATIO = Pattern.compile("비율|원래\\s*대로|처음\\s*대로|안정|골고루");
    private static final Pattern QUESTION = Pattern.compile("\\?|왜|뭐|무엇|어떻게|얼마나|언제|설명|알려\\s*줘|궁금");
    private static final Pattern PROTECT = Pattern.compile("유지|그대로|지키|살리|남기|줄이지\\s*말|건드리지\\s*말|빼고|제외");

    private static final Pattern WHY_ALERT = Pattern.compile(
            "(왜|이유|무슨|어째서).*(알림|안내)|(알림|안내).*(왜|이유|뭐야|뭔데|무슨)");

    private ChatRules() {}

    /** '왜 이런 알림이 왔어?'처럼 하락 안내를 받은 이유를 묻는지. */
    public static boolean asksWhyAlert(String text) {
        return text != null && WHY_ALERT.matcher(text).find();
    }

    /** 문장에서 원 단위 금액 하나를 읽는다. "30만", "35만 5천원", "300,000원", "5천원". */
    public static Optional<Long> amount(String text) {
        if (text == null) return Optional.empty();
        Matcher man = MAN.matcher(text);
        if (man.find()) {
            double value = Double.parseDouble(man.group(1)) * 10_000;
            if (man.group(2) != null) value += Long.parseLong(man.group(2)) * 1_000;
            return Optional.of(Math.round(value));
        }
        Matcher won = WON.matcher(text);
        if (won.find()) return Optional.of(Long.parseLong(won.group(1).replace(",", "")));
        Matcher cheon = CHEON.matcher(text);
        if (cheon.find()) return Optional.of(Long.parseLong(cheon.group(1)) * 1_000);
        return Optional.empty();
    }

    /** 보호자가 펀드·수익·비율·안정처럼 배분 선호를 직접 말했는지. 말하지 않았으면 모델이 선호를 지어내지 못하게 쓴다. */
    private static final Pattern DEPOSIT = Pattern.compile("예금|적금|예적금|통장|저축");

    /** 가드레일: 보호자가 해당 자산군(FUND/DEPOSIT)을 직접 언급했는지. 언급 없이 고정 조건을 만들면 거절한다. */
    public static boolean mentionsGroup(String text, String group) {
        if (text == null || group == null) return false;
        return switch (group.strip().toUpperCase(java.util.Locale.ROOT)) {
            case "FUND", "펀드" -> FUND.matcher(text).find();
            case "EQUITY_FUND" -> EQUITY.matcher(text).find();
            case "BOND_FUND" -> BOND.matcher(text).find();
            case "DEPOSIT", "예적금" -> DEPOSIT.matcher(text).find();
            default -> false;
        };
    }

    private static final Pattern AGREE = Pattern.compile(
            "^(그래|응|어|네|예|좋아|좋아요|ㅇㅇ|오케이|ok|okay|그렇게|그걸로|그거로|해\\s*줘|해\\s*주세요)(\\s*(해|해줘|해\\s*주세요|할게|하자|요))?[\\s!.~요]*$",
            Pattern.CASE_INSENSITIVE);

    /** "그래", "응", "그렇게 해줘"처럼 짧게 동의만 했는지. */
    public static boolean agrees(String text) {
        return text != null && text.strip().length() <= 12 && AGREE.matcher(text.strip()).matches();
    }

    /** 안전망용: 보호자가 그대로 두라고 한 자산군. 주식형·채권형 펀드 하나만 말하면 그 펀드만, 아니면 펀드 전체. */
    public static String fixedGroup(String text) {
        if (preference(text) != Preference.RETURN_SUPPORT) return null;
        boolean equity = EQUITY.matcher(text).find(), bond = BOND.matcher(text).find();
        if (equity && !bond) return "EQUITY_FUND";
        if (bond && !equity) return "BOND_FUND";
        return "FUND";
    }

    public static boolean mentionsPreference(String text) {
        return text != null && (FUND.matcher(text).find() || RATIO.matcher(text).find());
    }

    public static Preference preference(String text) {
        if (text == null) return Preference.NONE;
        if (FUND.matcher(text).find() && (PROTECT.matcher(text).find() || text.contains("수익")))
            return Preference.RETURN_SUPPORT;
        if (RATIO.matcher(text).find()) return Preference.KEEP_RATIO;
        return Preference.NONE;
    }

    public static ChatIntent interpret(String text, long currentMonthlyKrw) {
        String message = text == null ? "" : text.strip();
        var amount = amount(message);
        var preference = preference(message);
        if (amount.isPresent()) {
            long value = amount.get();
            // "5만 원 줄여줘", "5만 원만큼" 처럼 지금보다 줄일 금액을 말한 경우
            boolean reduceBy = REDUCE_BY.matcher(message).find()
                    || (REDUCE.matcher(message).find() && !message.matches(".*(으로|로|까지|만\\s*넣).*")
                            && value < currentMonthlyKrw / 2);
            return reduceBy
                    ? new ChatIntent(Action.REDUCE, null, value, preference, null)
                    : new ChatIntent(Action.REDUCE, value, null, preference, null);
        }
        if (QUESTION.matcher(message).find())
            return new ChatIntent(Action.QUESTION, null, null, preference, null);
        boolean protectsOnlyProduct = preference != Preference.NONE;
        if (KEEP.matcher(message).find() && !protectsOnlyProduct && !REDUCE.matcher(message).find())
            return new ChatIntent(Action.KEEP, null, null, Preference.NONE, null);
        if (REDUCE.matcher(message).find() || protectsOnlyProduct)
            return new ChatIntent(Action.REDUCE, null, null, preference, null);
        return new ChatIntent(Action.QUESTION, null, null, Preference.NONE, null);
    }
}
