package com.Hamalog.domain.member;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 필수 약관 개정 이력. 버전마다 새로 생기거나 내용이 바뀐 필수 동의 항목을 적는다.
 * 재동의 화면은 {@link #missingConsents} 가 돌려주는 항목만 보여주면 된다.
 *
 * <p>항목 이름은 동의 요청(TermsAgreementRequest.RequiredTerms)의 필드 이름과 같다.
 * 약관을 개정하면 여기에 버전을 추가하고 hamalog.terms.version 을 올린다.
 */
public final class TermsRevisions {

    /** 버전 → 그 버전에서 새로 동의받아야 하는 항목 (시행 순서대로) */
    private static final Map<String, List<String>> CHANGES = new LinkedHashMap<>();

    static {
        CHANGES.put("v1", List.of("ageOver14", "termsOfService", "privacyPolicy"));
        // 2026-11-29: 건강 정보(민감정보) 처리 별도 동의 (개인정보보호법 제23조, D42)
        CHANGES.put("v2", List.of("sensitiveInfo"));
    }

    private TermsRevisions() {
    }

    /**
     * 현재 버전에 맞추려면 새로 동의받아야 하는 필수 항목.
     *
     * @param agreedVersion  회원이 동의한 버전 (동의한 적 없으면 null)
     * @param currentVersion 현재 시행 중인 버전
     * @return 빠진 항목 (최신 상태면 빈 목록). 이력에 없는 버전이면 현재까지의 모든 항목
     */
    public static List<String> missingConsents(String agreedVersion, String currentVersion) {
        if (agreedVersion != null && agreedVersion.equals(currentVersion)) {
            return List.of();
        }
        List<String> versions = new ArrayList<>(CHANGES.keySet());
        int agreedIndex = agreedVersion == null ? -1 : versions.indexOf(agreedVersion);
        int currentIndex = versions.indexOf(currentVersion);
        if (currentIndex < 0) {
            currentIndex = versions.size() - 1;
        }

        Set<String> missing = new LinkedHashSet<>();
        for (int i = agreedIndex + 1; i <= currentIndex; i++) {
            missing.addAll(CHANGES.get(versions.get(i)));
        }
        return List.copyOf(missing);
    }
}
