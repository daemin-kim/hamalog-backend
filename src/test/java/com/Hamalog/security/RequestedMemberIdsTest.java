package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RequestedMemberIds 테스트 (옛 앱이 보내는 회원 ID)")
class RequestedMemberIdsTest {

    @Test
    @DisplayName("생략했거나 로그인한 회원과 같으면 통과")
    void absentOrSelf() {
        assertThatCode(() -> RequestedMemberIds.requireSelfOrAbsent(null, 1L)).doesNotThrowAnyException();
        assertThatCode(() -> RequestedMemberIds.requireSelfOrAbsent(1L, 1L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("다른 회원 ID 면 403 FORBIDDEN (조용히 내 데이터로 바꾸지 않는다)")
    void otherMember() {
        assertThatThrownBy(() -> RequestedMemberIds.requireSelfOrAbsent(2L, 1L))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }
}
