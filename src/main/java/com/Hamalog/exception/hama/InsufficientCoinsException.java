package com.Hamalog.exception.hama;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;

/**
 * 코인 부족 (409 INSUFFICIENT_COINS)
 *
 * 앱이 "코인이 15개 부족해요" 시트를 띄울 수 있게 부족한 코인을 에러 응답 details 에 담는다.
 */
@Getter
public class InsufficientCoinsException extends CustomException {

    private final int shortfall;
    private final int balance;
    private final int required;

    public InsufficientCoinsException(int balance, int required) {
        super(ErrorCode.INSUFFICIENT_COINS);
        this.balance = balance;
        this.required = required;
        this.shortfall = Math.max(0, required - balance);
    }

    /**
     * 에러 응답 details
     */
    public Map<String, Object> details() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("shortfall", shortfall);
        details.put("balance", balance);
        details.put("required", required);
        return details;
    }
}
