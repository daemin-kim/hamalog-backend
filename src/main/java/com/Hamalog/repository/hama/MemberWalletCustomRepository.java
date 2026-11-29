package com.Hamalog.repository.hama;

import java.time.LocalDateTime;

/**
 * 지갑 행 원자적 생성 (JPA 로는 "없으면 넣기"를 경합 없이 표현할 수 없어 네이티브 SQL 사용)
 */
public interface MemberWalletCustomRepository {

    /**
     * 지갑이 없으면 잔액 0 으로 만든다. 이미 있으면 아무것도 하지 않는다.
     *
     * 같은 회원의 첫 코인 요청 두 개가 동시에 와도 중복 키 오류로 실패하지 않는다 (MySQL).
     */
    void insertIfAbsent(Long memberId, LocalDateTime now);
}
