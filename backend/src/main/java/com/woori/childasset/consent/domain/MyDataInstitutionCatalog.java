package com.woori.childasset.consent.domain;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.domain.MockInstitutions.Institution;

/**
 * Institution selection for the demo. The display-only names are a snapshot for browsing,
 * not routing identifiers. The authenticated Mock discovery allowlist comes from the demo institutions.
 */
public final class MyDataInstitutionCatalog {
    private static final List<Group> OTHER_SECTORS = List.of(
            group("보험", "삼성생명", "한화생명", "교보생명", "신한라이프", "KB라이프생명",
                    "NH농협생명", "미래에셋생명", "흥국생명", "DB생명", "하나생명", "라이나생명", "AIA생명",
                    "삼성화재", "현대해상", "DB손해보험", "KB손해보험", "메리츠화재", "한화손해보험",
                    "롯데손해보험", "흥국화재", "NH농협손해보험", "하나손해보험"),
            group("증권", "미래에셋증권", "한국투자증권", "NH투자증권", "삼성증권", "KB증권", "키움증권",
                    "신한투자증권", "하나증권", "대신증권", "메리츠증권", "토스증권", "카카오페이증권",
                    "한화투자증권", "현대차증권", "유진투자증권", "유안타증권", "교보증권", "LS증권",
                    "SK증권", "DB증권", "iM증권", "IBK투자증권"),
            group("페이", "카카오페이", "네이버페이", "토스", "페이코", "쿠팡페이", "SSG페이",
                    "티머니", "다날", "KG이니시스", "갤럭시아머니트리", "트래블월렛"),
            group("저축은행", "SBI저축은행", "OK저축은행", "웰컴저축은행", "애큐온저축은행",
                    "KB저축은행", "신한저축은행", "하나저축은행", "NH저축은행", "한국투자저축은행",
                    "키움저축은행", "JT친애저축은행", "다올저축은행", "예가람저축은행", "푸른저축은행",
                    "대신저축은행", "한화저축은행", "우리금융저축은행", "유진저축은행"),
            group("통신", "SK텔레콤", "KT", "LG유플러스", "SK브로드밴드",
                    "KT엠모바일", "미디어로그", "LG헬로비전", "SK텔링크"),
            group("할부금융", "현대캐피탈", "KB캐피탈", "우리금융캐피탈", "신한캐피탈",
                    "하나캐피탈", "롯데캐피탈", "NH농협캐피탈", "IBK캐피탈", "JB우리캐피탈"),
            group("상호금융", "농협중앙회", "수협중앙회", "신협중앙회", "새마을금고중앙회", "산림조합중앙회"),
            group("보증보험", "SGI서울보증"),
            group("온라인투자연계금융·대부", "피플펀드", "에잇퍼센트", "투게더펀딩"),
            group("공공", "국세청", "관세청", "행정안전부", "국민건강보험공단", "국민연금공단", "공무원연금공단"));

    private MyDataInstitutionCatalog() {}

    public static List<Group> groups(List<Institution> selectable) {
        var banks = groupWithOptions("은행", Sector.BANK, selectable,
                "하나은행", "NH농협은행", "카카오뱅크", "케이뱅크", "토스뱅크", "SC제일은행", "한국씨티은행",
                "KDB산업은행", "한국수출입은행", "Sh수협은행", "iM뱅크", "BNK부산은행", "BNK경남은행",
                "광주은행", "전북은행", "제주은행", "우체국");
        var cards = groupWithOptions("카드", Sector.CARD, selectable,
                "KB국민카드", "삼성카드", "현대카드", "롯데카드", "하나카드", "BC카드", "NH농협카드");
        return Stream.concat(Stream.of(banks, cards), OTHER_SECTORS.stream()).toList();
    }

    private static Group groupWithOptions(String label, Sector sector, List<Institution> selectable, String... names) {
        var options = selectable.stream()
                .filter(institution -> institution.sector() == sector)
                .map(institution -> new Entry(institution.institutionName(), institution.institutionCode(), sector));
        return new Group(label, Stream.concat(options, referenceEntries(names)).toList());
    }

    private static Group group(String label, String... names) {
        return new Group(label, referenceEntries(names).toList());
    }

    private static Stream<Entry> referenceEntries(String... names) {
        return Arrays.stream(names).map(name -> new Entry(name, null, null));
    }

    public record Group(String label, List<Entry> institutions) {}

    public record Entry(String institutionName, String institutionCode, Sector sector) {}
}
