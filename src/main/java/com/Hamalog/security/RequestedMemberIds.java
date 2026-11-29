package com.Hamalog.security;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;

/**
 * 옛 앱이 본문·쿼리로 보내는 회원 ID (예: 등록 요청의 {@code memberId}, {@code ?userId=}) 확인.
 *
 * <p>누구의 데이터인지는 인증 주체가 정한다 ({@link com.Hamalog.security.annotation.CurrentMemberId}). 옛 필드는 받기만 한다:
 * 생략(null)하면 통과, 보냈는데 로그인한 회원과 다르면 403 FORBIDDEN — 남의 데이터를 달라는 요청을 조용히 내 데이터로
 * 바꿔 처리하지 않는다 (예전 소유권 검사와 같은 결과). 앱이 필드를 빼고 나면 지운다.
 */
public final class RequestedMemberIds {

    private RequestedMemberIds() {
    }

    public static void requireSelfOrAbsent(Long requestedMemberId, Long currentMemberId) {
        if (requestedMemberId != null && !requestedMemberId.equals(currentMemberId)) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }
    }
}
