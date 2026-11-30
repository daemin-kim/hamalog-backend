package com.Hamalog.service.common;

import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.validation.InvalidInputException;
import org.springframework.data.domain.PageRequest;

/**
 * 쿼리 파라미터 page·size 로 페이지 요청 만들기 (목록 API 공통)
 *
 * <p>{@code page < 0} 은 400 INVALID_PAGE_NUMBER, {@code size < 1} 은 400 INVALID_PAGE_SIZE, 100 을 넘는 size 는 100 으로 줄인다.
 * 예전에는 {@code ?size=0}·{@code ?page=-1} 이 PageRequest 생성에서 IllegalArgumentException → 500 + 서버 오류 알림이었다
 * (증상 기록·마음 일기 목록).
 */
public final class PageRequests {

    /** 한 페이지 최대 크기 (DoS 방지, 스케줄 목록과 같음) */
    public static final int MAX_PAGE_SIZE = 100;

    private PageRequests() {
    }

    public static PageRequest of(int page, int size) {
        if (page < 0) {
            throw new InvalidInputException(ErrorCode.INVALID_PAGE_NUMBER);
        }
        if (size < 1) {
            throw new InvalidInputException(ErrorCode.INVALID_PAGE_SIZE);
        }
        return PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE));
    }
}
