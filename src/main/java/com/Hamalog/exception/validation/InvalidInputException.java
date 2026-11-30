package com.Hamalog.exception.validation;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 입력값 검증 실패 예외
 *
 * <p>violations 를 주면 요청 검증(@Valid) 실패와 같은 모양의 응답이 된다 - {@code 400 INVALID_INPUT} +
 * {@code violations: {필드: 이유}}. 요청 DTO 만으로는 정할 수 없는 검증(예: 회원의 동의 이력에 따라 필요한 약관 항목)에 쓴다.
 */
public class InvalidInputException extends CustomException {

    private final Map<String, String> violations;

    public InvalidInputException(ErrorCode errorCode) {
        super(errorCode);
        this.violations = null;
    }

    /**
     * @param violations 필드 → 이유 (응답 violations)
     */
    public InvalidInputException(ErrorCode errorCode, Map<String, String> violations) {
        super(errorCode);
        this.violations = violations == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(violations));
    }

    /** 응답 violations (없으면 null) */
    public Map<String, String> getViolations() {
        return violations;
    }
}
