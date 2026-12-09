package com.woori.childasset.planreview.adjustment;

/**
 * 보호자의 채팅 입력을 해석한 결과. 금액은 원 단위이며, 실제 감액 계산과 검증은 서버가 한다.
 *
 * @param monthlyBudgetKrw 바꾼 뒤 월 납입 총액. 말하지 않았으면 null
 * @param reduceByKrw      지금보다 줄일 금액. 말하지 않았으면 null
 * @param answer           질문에 대한 짧은 답. 숫자를 넣지 않는다
 */
public record ChatIntent(
        Action action, Long monthlyBudgetKrw, Long reduceByKrw, Preference preference, String answer) {

    public enum Action { REDUCE, KEEP, QUESTION }

    /** 감액안 중 먼저 보고 싶은 쪽. 서버의 두 전략과 대응한다. */
    public enum Preference { NONE, KEEP_RATIO, RETURN_SUPPORT }

    public ChatIntent {
        if (action == null) action = Action.QUESTION;
        if (preference == null) preference = Preference.NONE;
    }

    /** 지금 월 납입액을 기준으로 바꾼 뒤 총액을 정한다. 정할 수 없으면 null. */
    public Long targetBudget(long currentMonthlyKrw) {
        if (monthlyBudgetKrw != null) return monthlyBudgetKrw;
        if (reduceByKrw != null) return currentMonthlyKrw - reduceByKrw;
        return null;
    }
}
