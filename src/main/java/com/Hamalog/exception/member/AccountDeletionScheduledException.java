package com.Hamalog.exception.member;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 탈퇴 유예 중인 계정 (403 ACCOUNT_DELETION_SCHEDULED)
 *
 * <p>details:
 * <ul>
 *   <li>{@code deletionDueAt} — 최종 삭제 예정 시각 ({@code yyyy-MM-dd'T'HH:mm:ss})</li>
 *   <li>{@code restoreToken}, {@code restoreTokenExpiresIn}(초) — 본인 확인을 마친 로그인(이메일·카카오·Apple)에만 준다.
 *       {@code POST /auth/account/restore} 로 탈퇴를 취소하고 로그인한다. refresh·기존 access token 요청에는 주지 않는다.</li>
 * </ul>
 */
public class AccountDeletionScheduledException extends StatusCustomException {

    private static final DateTimeFormatter DUE_AT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private AccountDeletionScheduledException(Map<String, Object> details) {
        super(ErrorCode.ACCOUNT_DELETION_SCHEDULED, HttpStatus.FORBIDDEN, details, null);
    }

    /** refresh·기존 access token 요청 (복구 토큰 없음) */
    public static AccountDeletionScheduledException of(LocalDateTime deletionDueAt) {
        return new AccountDeletionScheduledException(baseDetails(deletionDueAt));
    }

    /** 본인 확인을 마친 로그인 요청 (1회용 복구 토큰 포함) */
    public static AccountDeletionScheduledException withRestoreToken(
            LocalDateTime deletionDueAt, String restoreToken, long expiresInSeconds) {
        Map<String, Object> details = baseDetails(deletionDueAt);
        details.put("restoreToken", restoreToken);
        details.put("restoreTokenExpiresIn", expiresInSeconds);
        return new AccountDeletionScheduledException(details);
    }

    private static Map<String, Object> baseDetails(LocalDateTime deletionDueAt) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("deletionDueAt",
                deletionDueAt == null ? null : deletionDueAt.truncatedTo(ChronoUnit.SECONDS).format(DUE_AT_FORMAT));
        return details;
    }
}
