package com.Hamalog.security.consent;

import com.Hamalog.config.TermsProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * "현재 약관에 동의한 회원" 캐시 — 건강 기록 쓰기 요청마다 DB 를 보지 않게 한다.
 *
 * <p>동의한 상태만 캐시한다 (회원 ID → 동의한 약관 버전). 미동의 상태를 캐시하지 않으므로
 * 동의 직후 다른 서버 인스턴스에서 막히는 일이 없고, 동의를 기록하면 같은 인스턴스는 커밋 후 바로 동의 상태로 바꾼다.
 * 약관 버전이 바뀌면 캐시된 버전과 달라져 다시 DB 로 확인한다. 필수 동의 철회 API 는 없다.
 */
@Component
public class TermsConsentCache {

    private static final Duration TTL = Duration.ofMinutes(30);
    private static final long MAX_MEMBERS = 50_000;

    private final TermsProperties termsProperties;
    private final Cache<Long, String> agreedVersionByMember = Caffeine.newBuilder()
            .maximumSize(MAX_MEMBERS)
            .expireAfterWrite(TTL)
            .build();

    public TermsConsentCache(TermsProperties termsProperties) {
        this.termsProperties = termsProperties;
    }

    /** 현재 약관에 동의했다고 캐시돼 있는지 (false 면 DB 로 확인해야 한다) */
    public boolean isKnownAgreed(Long memberId) {
        return termsProperties.getVersion().equals(agreedVersionByMember.getIfPresent(memberId));
    }

    public void markAgreed(Long memberId) {
        agreedVersionByMember.put(memberId, termsProperties.getVersion());
    }

    /** 동의 기록이 커밋된 뒤 동의 상태로 바꾼다 (롤백되면 그대로) */
    public void markAgreedAfterCommit(Long memberId) {
        agreedVersionByMember.invalidate(memberId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    markAgreed(memberId);
                }
            });
        } else {
            markAgreed(memberId);
        }
    }

    public void evict(Long memberId) {
        agreedVersionByMember.invalidate(memberId);
    }
}
