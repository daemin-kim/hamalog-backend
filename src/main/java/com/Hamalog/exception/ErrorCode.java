package com.Hamalog.exception;

import lombok.Getter;

@Getter
public enum ErrorCode {

    // Business Logic Errors - Member
    MEMBER_NOT_FOUND("MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다."),
    DUPLICATE_MEMBER("DUPLICATE_MEMBER", "이미 존재하는 회원입니다."),
    INVALID_CURRENT_PASSWORD("INVALID_CURRENT_PASSWORD", "현재 비밀번호가 일치하지 않습니다."),
    PASSWORD_CONFIRM_MISMATCH("PASSWORD_CONFIRM_MISMATCH", "새 비밀번호와 확인 비밀번호가 일치하지 않습니다."),
    SAME_AS_CURRENT_PASSWORD("SAME_AS_CURRENT_PASSWORD", "새 비밀번호는 현재 비밀번호와 달라야 합니다."),
    NO_PROFILE_UPDATE_DATA("NO_PROFILE_UPDATE_DATA", "수정할 프로필 정보가 없습니다."),

    // Business Logic Errors - Medication
    MEDICATION_SCHEDULE_NOT_FOUND("SCHEDULE_NOT_FOUND", "복약 스케줄을 찾을 수 없습니다."),
    MEDICATION_RECORD_NOT_FOUND("RECORD_NOT_FOUND", "복약 기록을 찾을 수 없습니다."),
    MEDICATION_TIME_NOT_FOUND("TIME_NOT_FOUND", "복약 시간 정보를 찾을 수 없습니다."),
    INVALID_MEDICATION_SCHEDULE("INVALID_SCHEDULE", "유효하지 않은 복약 스케줄입니다."),
    INVALID_PRESCRIPTION_DAYS("INVALID_PRESCRIPTION_DAYS", "처방 일수는 1일 이상이어야 합니다."),
    INVALID_PER_DAY("INVALID_PER_DAY", "1일 복용 횟수는 1회 이상이어야 합니다."),
    INVALID_DATE_RANGE("INVALID_DATE_RANGE", "시작일은 처방일 이후여야 합니다."),
    DUPLICATE_GROUP_NAME("DUPLICATE_GROUP_NAME", "이미 존재하는 그룹 이름입니다."),
    DUPLICATE_MEDICATION_RECORD("DUPLICATE_MEDICATION_RECORD", "해당 날짜의 복용 기록이 이미 있습니다."),
    INVALID_DOSE_DATE("INVALID_DOSE_DATE", "기록할 수 없는 날짜입니다. 복약 기간 안에서 오늘부터 7일 전까지만 기록할 수 있습니다."),

    // Business Logic Errors - Side Effect
    SIDE_EFFECT_NOT_FOUND("SIDE_EFFECT_NOT_FOUND", "부작용 정보를 찾을 수 없습니다."),
    INVALID_SIDE_EFFECT_DEGREE("INVALID_DEGREE", "부작용 정도는 1-3 사이여야 합니다."),
    EMPTY_SIDE_EFFECT_LIST("EMPTY_SIDE_EFFECT_LIST", "부작용 목록이 비어있습니다."),

    // Business Logic Errors - 증상 마스터 · 수면 기록 (G12 / G13)
    DUPLICATE_SIDE_EFFECT_IN_RECORD("DUPLICATE_SIDE_EFFECT_IN_RECORD", "한 기록에 같은 증상을 두 번 넣을 수 없습니다."),
    SLEEP_RECORD_NOT_FOUND("SLEEP_RECORD_NOT_FOUND", "수면 기록을 찾을 수 없습니다."),
    SLEEP_RECORD_ALREADY_EXISTS("SLEEP_RECORD_ALREADY_EXISTS", "해당 날짜에 이미 수면 기록이 있습니다."),
    INVALID_SLEEP_PERIOD("INVALID_SLEEP_PERIOD", "기상 시각은 취침 시각보다 늦어야 하고 수면 시간은 24시간 이하여야 합니다."),
    INVALID_SLEEP_QUERY_RANGE("INVALID_SLEEP_QUERY_RANGE", "조회 시작일은 종료일보다 늦을 수 없고 최대 366일까지 조회할 수 있습니다."),

    // Business Logic Errors - 홈 캘린더 · 하루 로그 · 리포트 (G19 / G21 / G15)
    INVALID_QUERY_RANGE("INVALID_QUERY_RANGE", "조회 기간이 올바르지 않습니다. 시작일은 종료일보다 늦을 수 없고 최대 조회 기간을 넘을 수 없습니다."),
    INVALID_REPORT_PERIOD("INVALID_REPORT_PERIOD", "리포트 기간은 7일, 30일, 60일 중 하나여야 합니다."),

    // Business Logic Errors - 하마씨 꾸미기 · 코인 · 미션 (H)
    AVATAR_ITEM_NOT_FOUND("AVATAR_ITEM_NOT_FOUND", "아이템을 찾을 수 없습니다."),
    ITEM_NOT_OWNED("ITEM_NOT_OWNED", "보유하지 않은 아이템은 착용할 수 없습니다."),
    ITEM_SLOT_MISMATCH("ITEM_SLOT_MISMATCH", "아이템을 다른 슬롯에 착용할 수 없습니다."),
    INSUFFICIENT_COINS("INSUFFICIENT_COINS", "코인이 부족합니다."),
    IDEMPOTENCY_KEY_REQUIRED("IDEMPOTENCY_KEY_REQUIRED",
            "Idempotency-Key 헤더가 필요합니다. (1~100자, 영문·숫자·-·_·.·:)"),

    // Business Logic Errors - Mood Diary
    MOOD_DIARY_NOT_FOUND("MOOD_DIARY_NOT_FOUND", "마음 일기를 찾을 수 없습니다."),
    DIARY_ALREADY_EXISTS("DIARY_ALREADY_EXISTS", "해당 날짜에 이미 일기가 작성되어 있습니다."),
    INVALID_DIARY_TYPE("INVALID_DIARY_TYPE", "유효하지 않은 일기 형식입니다."),
    INVALID_MOOD_TYPE("INVALID_MOOD_TYPE", "유효하지 않은 기분 타입입니다."),
    TEMPLATE_ANSWER_REQUIRED("TEMPLATE_ANSWER_REQUIRED", "템플릿 형식에서는 모든 질문에 답변이 필요합니다."),
    FREE_CONTENT_REQUIRED("FREE_CONTENT_REQUIRED", "자유 형식에서는 내용이 필요합니다."),

    // Business Logic Errors - Notification
    NOTIFICATION_SETTINGS_NOT_FOUND("NOTIFICATION_SETTINGS_NOT_FOUND", "알림 설정을 찾을 수 없습니다."),
    FCM_TOKEN_NOT_FOUND("FCM_TOKEN_NOT_FOUND", "FCM 토큰을 찾을 수 없습니다."),
    FCM_SEND_FAILED("FCM_SEND_FAILED", "푸시 알림 전송에 실패했습니다."),
    INVALID_DEVICE_TYPE("INVALID_DEVICE_TYPE", "유효하지 않은 디바이스 타입입니다."),

    // Authorization and Security Errors
    UNAUTHORIZED("UNAUTHORIZED", "인증이 필요합니다."),
    FORBIDDEN("FORBIDDEN", "접근 권한이 없습니다."),
    INVALID_TOKEN("INVALID_TOKEN", "유효하지 않은 토큰입니다."),
    TOKEN_EXPIRED("TOKEN_EXPIRED", "토큰이 만료되었습니다."),
    TOKEN_BLACKLISTED("TOKEN_BLACKLISTED", "무효화된 토큰입니다."),
    INVALID_REFRESH_TOKEN("INVALID_REFRESH_TOKEN", "유효하지 않은 Refresh Token입니다."),
    REFRESH_TOKEN_EXPIRED("REFRESH_TOKEN_EXPIRED", "Refresh Token이 만료되었습니다."),
    REFRESH_TOKEN_REVOKED("REFRESH_TOKEN_REVOKED", "폐기된 Refresh Token입니다."),

    // OAuth2 Errors
    OAUTH2_CONFIG_ERROR("OAUTH2_CONFIG_ERROR", "OAuth2 설정 오류가 발생했습니다."),
    OAUTH2_INIT_ERROR("OAUTH2_INIT_ERROR", "OAuth2 초기화 중 오류가 발생했습니다."),
    OAUTH2_TOKEN_EXCHANGE_FAILED("TOKEN_EXCHANGE_FAILED", "토큰 교환에 실패했습니다."),
    OAUTH2_USER_INFO_FAILED("USER_INFO_FAILED", "사용자 정보 조회에 실패했습니다."),
    OAUTH2_INVALID_CODE("INVALID_AUTH_CODE", "유효하지 않은 인증 코드입니다."),
    OAUTH2_STATE_VALIDATION_FAILED("CSRF_VALIDATION_FAILED", "CSRF 검증에 실패했습니다."),
    OAUTH2_AUTHORIZATION_FAILED("AUTHORIZATION_FAILED", "OAuth2 인증에 실패했습니다."),

    // ===== 계정·약관 동의·카카오 앱 로그인 (2026-11 추가, HTTP 상태는 GlobalExceptionHandler 에서 함께 지정) =====
    KAKAO_TOKEN_INVALID("KAKAO_TOKEN_INVALID", "카카오 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),
    KAKAO_API_ERROR("KAKAO_API_ERROR", "카카오 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    KAKAO_LOGIN_NOT_CONFIGURED("KAKAO_LOGIN_NOT_CONFIGURED", "카카오 로그인 설정이 완료되지 않았습니다."),
    APPLE_TOKEN_INVALID("APPLE_TOKEN_INVALID", "Apple 로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),
    APPLE_API_ERROR("APPLE_API_ERROR", "Apple 서버와 통신하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    APPLE_LOGIN_NOT_CONFIGURED("APPLE_LOGIN_NOT_CONFIGURED", "Apple 로그인 설정이 완료되지 않았습니다."),
    APPLE_NOTIFICATION_INVALID("APPLE_NOTIFICATION_INVALID", "Apple 알림을 검증하지 못했습니다."),
    TERMS_REQUIRED_NOT_AGREED("TERMS_REQUIRED_NOT_AGREED", "필수 약관에 모두 동의해 주세요."),
    TERMS_VERSION_MISMATCH("TERMS_VERSION_MISMATCH", "약관이 개정되었습니다. 최신 약관을 확인해 주세요."),
    TERMS_NOT_AGREED("TERMS_NOT_AGREED", "필수 약관에 동의한 뒤 변경할 수 있습니다."),
    NO_CONSENT_UPDATE_DATA("NO_CONSENT_UPDATE_DATA", "변경할 동의 항목이 없습니다."),
    // ===== (계정·약관 동의·카카오 앱 로그인 끝) =====

    // ===== 로그인 세션 · 복약 그룹 · 약관 미동의 쓰기 차단 (gaps G-I·G3, HTTP 상태는 GlobalExceptionHandler) =====
    SESSION_NOT_FOUND("SESSION_NOT_FOUND", "로그인 세션을 찾을 수 없습니다."),
    MEDICATION_GROUP_NOT_FOUND("MEDICATION_GROUP_NOT_FOUND", "복약 그룹을 찾을 수 없습니다."),
    TERMS_CONSENT_REQUIRED("TERMS_CONSENT_REQUIRED", "약관에 동의한 뒤 건강 기록을 저장할 수 있어요."),
    // ===== (로그인 세션 · 복약 그룹 · 약관 미동의 쓰기 차단 끝) =====

    // Validation Errors
    BAD_REQUEST("BAD_REQUEST", "잘못된 요청입니다."),
    INVALID_INPUT("INVALID_INPUT", "입력값이 유효하지 않습니다."),
    INVALID_PARAMETER("INVALID_PARAMETER", "파라미터가 유효하지 않습니다."),
    MISSING_REQUIRED_FIELD("MISSING_REQUIRED_FIELD", "필수 필드가 누락되었습니다."),
    INVALID_PAGE_SIZE("INVALID_PAGE_SIZE", "페이지 크기는 1-100 사이여야 합니다."),
    INVALID_PAGE_NUMBER("INVALID_PAGE_NUMBER", "페이지 번호는 0 이상이어야 합니다."),

    // File Errors
    FILE_SAVE_FAIL("FILE_SAVE_FAIL", "파일 저장에 실패했습니다."),
    FILE_SIZE_EXCEEDED("FILE_SIZE_EXCEEDED", "파일 크기가 제한을 초과했습니다."),
    INVALID_FILE_TYPE("INVALID_FILE_TYPE", "지원하지 않는 파일 형식입니다."),
    FILE_NOT_FOUND("FILE_NOT_FOUND", "파일을 찾을 수 없습니다."),

    // Concurrency Errors
    OPTIMISTIC_LOCK_FAILED("OPTIMISTIC_LOCK_FAILED", "다른 사용자가 데이터를 수정했습니다. 다시 시도해주세요."),
    RESOURCE_CONFLICT("RESOURCE_CONFLICT", "리소스 충돌이 발생했습니다."),

    // External API Errors
    EXTERNAL_API_ERROR("EXTERNAL_API_ERROR", "외부 API 호출 중 오류가 발생했습니다."),
    EXTERNAL_API_TIMEOUT("EXTERNAL_API_TIMEOUT", "외부 API 응답 시간이 초과되었습니다."),

    // System Errors
    INTERNAL_SERVER_ERROR("INTERNAL_ERROR", "서버 내부 오류가 발생했습니다."),
    DATABASE_ERROR("DATABASE_ERROR", "데이터베이스 오류가 발생했습니다."),
    CACHE_ERROR("CACHE_ERROR", "캐시 처리 중 오류가 발생했습니다.");

    private final String code;
    private final String message;

    ErrorCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    /**
     * CustomException으로 변환
     */
    public CustomException toException() {
        return new CustomException(this);
    }
}
