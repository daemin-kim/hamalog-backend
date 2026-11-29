package com.Hamalog.security.consent;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.security.RequestPaths;
import com.Hamalog.service.auth.MemberConsentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 약관 미동의 회원의 건강 기록 쓰기 차단 (gaps G3: 개인정보 수집·이용 동의 없이 건강정보 저장 불가)
 *
 * <p>{@link HealthDataWritePaths} 의 경로·메서드만 본다. 컨트롤러·서비스 코드는 건드리지 않으므로
 * 새 건강 기록 API 도 경로만 목록에 더하면 같은 규칙을 받는다.
 * 막히면 403 TERMS_CONSENT_REQUIRED (표준 ErrorResponse) → 앱은 약관 화면을 띄우고 POST /member/terms 후 다시 시도한다.
 *
 * <p>동의 여부는 {@link TermsConsentCache} 를 먼저 보고, 없을 때만 DB 를 본다 (동의한 회원은 30분에 한 번).
 *
 * <p>경로는 원문 {@code getRequestURI()} 가 아니라 디스패처와 같은 디코딩·정규화 경로({@link RequestPaths})로 비교한다.
 * 예전에는 {@code POST /mood-diar%79} 가 원문 비교를 빠져나가 동의 없이 마음 일기가 저장됐다.
 * 인코딩된 구분자 등 뜻이 모호한 경로는 400 INVALID_REQUEST_PATH.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TermsConsentInterceptor implements HandlerInterceptor {

    private final TermsConsentCache termsConsentCache;
    private final MemberConsentService memberConsentService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = RequestPaths.lookupPath(request)
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST_PATH));
        if (!HealthDataWritePaths.isProtected(request.getMethod(), path)) {
            return true;
        }
        Long memberId = currentMemberId();
        if (memberId == null || termsConsentCache.isKnownAgreed(memberId)) {
            // 인증 전 요청은 시큐리티가 401 로 막는다
            return true;
        }
        if (memberConsentService.isTermsConsentRequired(memberId)) {
            log.info("[CONSENT] 약관 미동의 회원의 건강 기록 쓰기 차단 - memberId: {}, {} {}", memberId, request.getMethod(), path);
            throw new CustomException(ErrorCode.TERMS_CONSENT_REQUIRED);
        }
        termsConsentCache.markAgreed(memberId);
        return true;
    }

    private Long currentMemberId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CustomUserDetails userDetails) {
            return userDetails.getMemberId();
        }
        return null;
    }
}
