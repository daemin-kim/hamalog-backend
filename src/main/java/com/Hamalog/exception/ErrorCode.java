package com.Hamalog.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 에러 코드 - HTTP 상태·응답 code·메시지를 한곳에서 정한다.
 *
 * <p>GlobalExceptionHandler 는 상태를 따로 고르지 않고 {@link #getHttpStatus()} 를 그대로 쓴다.
 * 5xx 는 서버 문제라 ERROR 로그 + Discord 알림, 4xx 는 클라이언트 문제라 알림 없이 WARN/INFO 로그만 남긴다.
 * 새 코드를 추가할 때는 상태를 반드시 함께 정한다 (예전에는 빠뜨리면 400 이 되어 서버 오류가 클라이언트 오류처럼 보였다).
 */
@Getter
public enum ErrorCode {

    // Business Logic Errors - Member
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다."),
    DUPLICATE_MEMBER(HttpStatus.CONFLICT, "DUPLICATE_MEMBER", "이미 존재하는 회원입니다."),
    INVALID_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "현재 비밀번호가 일치하지 않습니다."),
    PASSWORD_CONFIRM_MISMATCH(HttpStatus.BAD_REQUEST, "PASSWORD_CONFIRM_MISMATCH", "새 비밀번호와 확인 비밀번호가 일치하지 않습니다."),
    SAME_AS_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "SAME_AS_CURRENT_PASSWORD", "새 비밀번호는 현재 비밀번호와 달라야 합니다."),
    NO_PROFILE_UPDATE_DATA(HttpStatus.BAD_REQUEST, "NO_PROFILE_UPDATE_DATA", "수정할 프로필 정보가 없습니다."),

    // Business Logic Errors - Medication
    MEDICATION_SCHEDULE_NOT_FOUND(HttpStatus.NOT_FOUND, "SCHEDULE_NOT_FOUND", "복약 스케줄을 찾을 수 없습니다."),
    MEDICATION_RECORD_NOT_FOUND(HttpStatus.NOT_FOUND, "RECORD_NOT_FOUND", "복약 기록을 찾을 수 없습니다."),
    MEDICATION_TIME_NOT_FOUND(HttpStatus.NOT_FOUND, "TIME_NOT_FOUND", "복약 시간 정보를 찾을 수 없습니다."),
    INVALID_PRESCRIPTION_DAYS(HttpStatus.BAD_REQUEST, "INVALID_PRESCRIPTION_DAYS", "처방일수는 1~365일로 입력해 주세요."),
    INVALID_PER_DAY(HttpStatus.BAD_REQUEST, "INVALID_PER_DAY", "1일 복용 횟수는 1회 이상이어야 합니다."),
    INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "시작일은 처방일 이후여야 합니다."),
    INVALID_START_DATE(HttpStatus.BAD_REQUEST, "INVALID_START_DATE", "복용 시작일은 오늘 기준 1년 전부터 1년 뒤까지 정할 수 있어요."),
    DUPLICATE_GROUP_NAME(HttpStatus.CONFLICT, "DUPLICATE_GROUP_NAME", "이미 존재하는 그룹 이름입니다."),
    DUPLICATE_MEDICATION_RECORD(HttpStatus.CONFLICT, "DUPLICATE_MEDICATION_RECORD", "해당 날짜의 복용 기록이 이미 있습니다."),
    INVALID_DOSE_DATE(HttpStatus.BAD_REQUEST, "INVALID_DOSE_DATE", "기록할 수 없는 날짜입니다. 복약 기간 안에서 오늘을 포함한 최근 7일만 기록할 수 있습니다."),
    TOO_MANY_MEDICATION_TIMES(HttpStatus.BAD_REQUEST, "TOO_MANY_MEDICATION_TIMES", "약 하나에 복용 시각은 20개까지 둘 수 있어요."),
    DUPLICATE_MEDICATION_TIME(HttpStatus.CONFLICT, "DUPLICATE_MEDICATION_TIME", "이미 같은 복용 시각이 있어요."),
    TOO_MANY_MEDICATION_SCHEDULES(HttpStatus.BAD_REQUEST, "TOO_MANY_MEDICATION_SCHEDULES", "약은 200개까지 등록할 수 있어요."),

    // Business Logic Errors - Side Effect
    SIDE_EFFECT_NOT_FOUND(HttpStatus.NOT_FOUND, "SIDE_EFFECT_NOT_FOUND", "부작용 정보를 찾을 수 없습니다."),
    INVALID_SIDE_EFFECT_DEGREE(HttpStatus.BAD_REQUEST, "INVALID_DEGREE", "부작용 정도는 1-3 사이여야 합니다."),
    EMPTY_SIDE_EFFECT_LIST(HttpStatus.BAD_REQUEST, "EMPTY_SIDE_EFFECT_LIST", "부작용 목록이 비어있습니다."),

    // Business Logic Errors - 증상 마스터 · 수면 기록 (G12 / G13)
    DUPLICATE_SIDE_EFFECT_IN_RECORD(HttpStatus.BAD_REQUEST, "DUPLICATE_SIDE_EFFECT_IN_RECORD", "한 기록에 같은 증상을 두 번 넣을 수 없습니다."),
    SLEEP_RECORD_NOT_FOUND(HttpStatus.NOT_FOUND, "SLEEP_RECORD_NOT_FOUND", "수면 기록을 찾을 수 없습니다."),
    SLEEP_RECORD_ALREADY_EXISTS(HttpStatus.CONFLICT, "SLEEP_RECORD_ALREADY_EXISTS", "해당 날짜에 이미 수면 기록이 있습니다."),
    INVALID_SLEEP_PERIOD(HttpStatus.BAD_REQUEST, "INVALID_SLEEP_PERIOD", "기상 시각은 취침 시각보다 늦어야 하고 수면 시간은 24시간 이하여야 합니다."),
    INVALID_SLEEP_QUERY_RANGE(HttpStatus.BAD_REQUEST, "INVALID_SLEEP_QUERY_RANGE", "조회 시작일은 종료일보다 늦을 수 없고 최대 366일까지 조회할 수 있습니다."),

    // Business Logic Errors - 홈 캘린더 · 하루 로그 · 리포트 (G19 / G21 / G15)
    INVALID_QUERY_RANGE(HttpStatus.BAD_REQUEST, "INVALID_QUERY_RANGE", "조회 기간이 올바르지 않습니다. 시작일은 종료일보다 늦을 수 없고 최대 조회 기간을 넘을 수 없습니다."),
    /** 같은 회원의 내보내기가 아직 진행 중 (회원당 1개) - Retry-After 와 함께 DetailedCustomException 으로 던진다 */
    EXPORT_IN_PROGRESS(HttpStatus.TOO_MANY_REQUESTS, "EXPORT_IN_PROGRESS", "이미 내보내기 파일을 만들고 있어요. 잠시 후 다시 시도해 주세요."),
    INVALID_REPORT_PERIOD(HttpStatus.BAD_REQUEST, "INVALID_REPORT_PERIOD", "리포트 기간은 7일, 30일, 60일 중 하나여야 합니다."),

    // Business Logic Errors - 하마씨 꾸미기 · 코인 · 미션 (H)
    AVATAR_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "AVATAR_ITEM_NOT_FOUND", "아이템을 찾을 수 없습니다."),
    ITEM_NOT_OWNED(HttpStatus.CONFLICT, "ITEM_NOT_OWNED", "보유하지 않은 아이템은 착용할 수 없습니다."),
    ITEM_SLOT_MISMATCH(HttpStatus.BAD_REQUEST, "ITEM_SLOT_MISMATCH", "아이템을 다른 슬롯에 착용할 수 없습니다."),
    INSUFFICIENT_COINS(HttpStatus.CONFLICT, "INSUFFICIENT_COINS", "코인이 부족합니다."),
    IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED",
            "Idempotency-Key 헤더가 필요합니다. (1~100자, 영문·숫자·-·_·.·:)"),

    // Business Logic Errors - Mood Diary
    MOOD_DIARY_NOT_FOUND(HttpStatus.NOT_FOUND, "MOOD_DIARY_NOT_FOUND", "마음 일기를 찾을 수 없습니다."),
    DIARY_ALREADY_EXISTS(HttpStatus.CONFLICT, "DIARY_ALREADY_EXISTS", "해당 날짜에 이미 일기가 작성되어 있습니다."),
    INVALID_DIARY_TYPE(HttpStatus.BAD_REQUEST, "INVALID_DIARY_TYPE", "유효하지 않은 일기 형식입니다."),

    // Business Logic Errors - Notification
    NOTIFICATION_SETTINGS_NOT_FOUND(HttpStatus.NOT_FOUND, "NOTIFICATION_SETTINGS_NOT_FOUND", "알림 설정을 찾을 수 없습니다."),

    // Authorization and Security Errors
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "인증이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN", "접근 권한이 없습니다."),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "유효하지 않은 토큰입니다."),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "TOKEN_EXPIRED", "토큰이 만료되었습니다."),
    TOKEN_BLACKLISTED(HttpStatus.UNAUTHORIZED, "TOKEN_BLACKLISTED", "무효화된 토큰입니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "유효하지 않은 Refresh Token입니다."),
    REFRESH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_EXPIRED", "Refresh Token이 만료되었습니다."),
    REFRESH_TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REVOKED", "폐기된 Refresh Token입니다."),
    /** 웹(X-Client (Web))이 본문 토큰도 refresh 쿠키도 없이 갱신을 요청 — 첫 방문·로그아웃 뒤·credentials 누락 */
    REFRESH_TOKEN_MISSING(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_MISSING", "로그인 정보가 없습니다. 다시 로그인해 주세요."),
    /** refresh 쿠키로 온 요청인데 웹 앱 X-Client 헤더가 없거나 Origin 이 허용 목록 밖 (교차 사이트 요청 차단, RefreshTokenCookies) */
    REFRESH_COOKIE_REJECTED(HttpStatus.FORBIDDEN, "REFRESH_COOKIE_REJECTED", "허용되지 않은 요청입니다."),

    // ===== 계정·약관 동의·카카오 앱 로그인 (2026-11 추가) =====
    KAKAO_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "KAKAO_TOKEN_INVALID", "카카오 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),
    KAKAO_API_ERROR(HttpStatus.BAD_GATEWAY, "KAKAO_API_ERROR", "카카오 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    KAKAO_LOGIN_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "KAKAO_LOGIN_NOT_CONFIGURED", "카카오 로그인 설정이 완료되지 않았습니다."),
    APPLE_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "APPLE_TOKEN_INVALID", "Apple 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),
    APPLE_API_ERROR(HttpStatus.BAD_GATEWAY, "APPLE_API_ERROR", "Apple 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    APPLE_LOGIN_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "APPLE_LOGIN_NOT_CONFIGURED", "Apple 로그인 설정이 완료되지 않았습니다."),
    APPLE_NOTIFICATION_INVALID(HttpStatus.BAD_REQUEST, "APPLE_NOTIFICATION_INVALID", "Apple 알림을 검증하지 못했습니다."),
    GOOGLE_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "GOOGLE_TOKEN_INVALID", "Google 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),
    GOOGLE_API_ERROR(HttpStatus.BAD_GATEWAY, "GOOGLE_API_ERROR", "Google 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    GOOGLE_LOGIN_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_LOGIN_NOT_CONFIGURED", "Google 로그인 설정이 완료되지 않았습니다."),
    TERMS_REQUIRED_NOT_AGREED(HttpStatus.BAD_REQUEST, "TERMS_REQUIRED_NOT_AGREED", "필수 약관에 모두 동의해 주세요."),
    TERMS_VERSION_MISMATCH(HttpStatus.BAD_REQUEST, "TERMS_VERSION_MISMATCH", "약관이 개정되었습니다. 최신 약관을 확인해 주세요."),
    TERMS_NOT_AGREED(HttpStatus.CONFLICT, "TERMS_NOT_AGREED", "필수 약관에 동의한 뒤 변경할 수 있습니다."),
    NO_CONSENT_UPDATE_DATA(HttpStatus.BAD_REQUEST, "NO_CONSENT_UPDATE_DATA", "변경할 동의 항목이 없습니다."),
    // ===== (계정·약관 동의·카카오 앱 로그인 끝) =====

    // ===== 로그인 세션 · 복약 그룹 · 약관 미동의 쓰기 차단 (gaps G-I·G3) =====
    SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "로그인 세션을 찾을 수 없습니다."),
    MEDICATION_GROUP_NOT_FOUND(HttpStatus.NOT_FOUND, "MEDICATION_GROUP_NOT_FOUND", "복약 그룹을 찾을 수 없습니다."),
    TERMS_CONSENT_REQUIRED(HttpStatus.FORBIDDEN, "TERMS_CONSENT_REQUIRED", "약관에 동의한 뒤 건강 기록을 저장할 수 있어요."),
    // ===== (로그인 세션 · 복약 그룹 · 약관 미동의 쓰기 차단 끝) =====

    // ===== 계정 보호 (2026-11 보안 점검). details·헤더가 필요한 코드는 DetailedCustomException 으로 던진다 =====
    RESERVED_EMAIL_DOMAIN(HttpStatus.BAD_REQUEST, "RESERVED_EMAIL_DOMAIN", "사용할 수 없는 이메일 주소입니다."),
    SOCIAL_ACCOUNT_CONFLICT(HttpStatus.CONFLICT, "SOCIAL_ACCOUNT_CONFLICT", "이 소셜 계정으로는 로그인할 수 없어요. 고객센터에 문의해 주세요."),
    ACCOUNT_DELETION_SCHEDULED(HttpStatus.FORBIDDEN, "ACCOUNT_DELETION_SCHEDULED", "탈퇴를 신청한 계정이에요. 탈퇴를 취소하면 다시 이용할 수 있어요."),
    RESTORE_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "RESTORE_TOKEN_INVALID", "탈퇴 취소 시간이 지났어요. 다시 로그인해 주세요."),
    LOGIN_TEMPORARILY_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_TEMPORARILY_LOCKED", "로그인 시도가 너무 많아요. 잠시 후 다시 시도해 주세요."),
    /** 비밀번호 변경에서 현재 비밀번호를 15분 안에 5번 틀림 — 잠그는 응답과 함께 그 요청의 세션도 끝난다 (MemberProfileService) */
    PASSWORD_CHANGE_TEMPORARILY_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "PASSWORD_CHANGE_TEMPORARILY_LOCKED",
            "현재 비밀번호를 너무 많이 틀렸어요. 잠시 후 다시 로그인해 주세요."),
    INVALID_REQUEST_PATH(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_PATH", "요청 경로가 올바르지 않습니다."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "일시적으로 요청을 처리할 수 없어요. 잠시 후 다시 시도해 주세요."),
    // ===== (계정 보호 끝) =====

    // Validation Errors
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "잘못된 요청입니다."),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "입력값이 유효하지 않습니다."),
    INVALID_PARAMETER(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "파라미터가 유효하지 않습니다."),
    MISSING_REQUIRED_FIELD(HttpStatus.BAD_REQUEST, "MISSING_REQUIRED_FIELD", "필수 필드가 누락되었습니다."),
    INVALID_PAGE_SIZE(HttpStatus.BAD_REQUEST, "INVALID_PAGE_SIZE", "페이지 크기는 1-100 사이여야 합니다."),
    INVALID_PAGE_NUMBER(HttpStatus.BAD_REQUEST, "INVALID_PAGE_NUMBER", "페이지 번호는 0 이상이어야 합니다."),

    // File Errors
    FILE_SAVE_FAIL(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_SAVE_FAIL", "파일 저장에 실패했습니다."),
    FILE_SIZE_EXCEEDED(HttpStatus.CONTENT_TOO_LARGE, "FILE_SIZE_EXCEEDED", "파일 크기가 제한을 초과했습니다."),
    INVALID_FILE_TYPE(HttpStatus.BAD_REQUEST, "INVALID_FILE_TYPE", "지원하지 않는 파일 형식입니다."),
    FILE_NOT_FOUND(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "파일을 찾을 수 없습니다."),

    // 요청 형식 오류 (Spring MVC 가 던지는 예외 - GlobalExceptionHandler)
    MESSAGE_NOT_READABLE(HttpStatus.BAD_REQUEST, "MESSAGE_NOT_READABLE", "요청 본문을 읽을 수 없습니다."),
    MISSING_REQUEST_PART(HttpStatus.BAD_REQUEST, "MISSING_REQUEST_PART", "필요한 요청 파트가 없습니다."),
    INVALID_MULTIPART(HttpStatus.BAD_REQUEST, "INVALID_MULTIPART", "multipart 요청 형식이 올바르지 않습니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 Content-Type 입니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "지원하지 않는 HTTP 메서드입니다"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "요청하신 리소스를 찾을 수 없습니다"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "해당 리소스에 접근할 권한이 없습니다"),

    // Concurrency Errors
    OPTIMISTIC_LOCK_FAILED(HttpStatus.CONFLICT, "OPTIMISTIC_LOCK_FAILED", "다른 사용자가 데이터를 수정했습니다. 다시 시도해주세요."),
    RESOURCE_CONFLICT(HttpStatus.CONFLICT, "RESOURCE_CONFLICT", "리소스 충돌이 발생했습니다."),

    // External API Errors
    EXTERNAL_API_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "EXTERNAL_API_TIMEOUT", "외부 API 응답 시간이 초과되었습니다."),

    // System Errors
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "서버 내부 오류가 발생했습니다."),
    DATABASE_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "DATABASE_ERROR", "데이터베이스 오류가 발생했습니다."),
    CACHE_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "CACHE_ERROR", "캐시 처리 중 오류가 발생했습니다.");

    private final HttpStatus httpStatus;
    private final String code;
    private final String message;

    ErrorCode(HttpStatus httpStatus, String code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }

    /** 서버 쪽 문제(5xx)인지 - 알림·ERROR 로그 대상 */
    public boolean isServerError() {
        return httpStatus.is5xxServerError();
    }

    /**
     * CustomException으로 변환
     */
    public CustomException toException() {
        return new CustomException(this);
    }
}
