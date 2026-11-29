package com.Hamalog.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.security.LoginHistory;
import com.Hamalog.domain.security.LoginHistory.DeviceType;
import com.Hamalog.domain.security.LoginHistory.LoginStatus;
import com.Hamalog.dto.auth.response.LoginHistoryListResponse;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.security.LoginClient;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@DisplayName("LoginHistoryService 테스트")
class LoginHistoryServiceTest {

    private static final String IPHONE_SAFARI =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 "
                    + "(KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1";

    @Mock
    private LoginHistoryRepository loginHistoryRepository;

    @Mock
    private MemberRepository memberRepository;

    private LoginHistoryService loginHistoryService;

    private Member member;

    @BeforeEach
    void setUp() {
        loginHistoryService = new LoginHistoryService(loginHistoryRepository, memberRepository, 90);
        member = Member.builder().memberId(1L).loginId("test@example.com").build();
    }

    @Nested
    @DisplayName("로그인 실패 기록")
    class RecordLoginFailure {

        @Test
        @DisplayName("성공: 비밀번호가 틀리면 기기 이름과 함께 실패 기록을 남긴다 (세션 없음)")
        void success() {
            when(memberRepository.findByLoginId("test@example.com")).thenReturn(Optional.of(member));

            loginHistoryService.recordLoginFailure("test@example.com",
                    new LoginClient("192.168.1.1", IPHONE_SAFARI, null), "BAD_CREDENTIALS");

            ArgumentCaptor<LoginHistory> captor = ArgumentCaptor.forClass(LoginHistory.class);
            verify(loginHistoryRepository).save(captor.capture());
            LoginHistory saved = captor.getValue();
            assertThat(saved.getLoginStatus()).isEqualTo(LoginStatus.FAILED);
            assertThat(saved.getFailureReason()).isEqualTo("BAD_CREDENTIALS");
            assertThat(saved.getSessionId()).isNull();
            assertThat(saved.getIsActive()).isFalse();
            assertThat(saved.getDeviceName()).isEqualTo("Safari · iPhone");
            assertThat(saved.getDeviceType()).isEqualTo(DeviceType.MOBILE);
        }

        @Test
        @DisplayName("없는 이메일은 기록하지 않는다")
        void unknownLoginId() {
            when(memberRepository.findByLoginId("nobody@example.com")).thenReturn(Optional.empty());

            loginHistoryService.recordLoginFailure("nobody@example.com", LoginClient.UNKNOWN, "BAD_CREDENTIALS");

            verify(loginHistoryRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("로그인 기록 조회")
    class GetLoginHistory {

        @Test
        @DisplayName("성공: 보관 기간(90일) 안의 기록과 최근 7일 실패 횟수를 준다")
        void success() {
            LoginHistory history = LoginHistory.builder()
                    .member(member).ipAddress("127.0.0.1").userAgent(IPHONE_SAFARI)
                    .loginStatus(LoginStatus.FAILED).build();
            when(loginHistoryRepository
                    .findByMember_MemberIdAndLoginTimeGreaterThanEqualOrderByLoginTimeDescLoginHistoryIdDesc(
                            eq(1L), any(LocalDateTime.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(history), PageRequest.of(0, 20), 1));
            when(loginHistoryRepository.countByStatusSince(eq(1L), eq(LoginStatus.FAILED), any(LocalDateTime.class)))
                    .thenReturn(4L);

            LoginHistoryListResponse response = loginHistoryService.getLoginHistory(1L, 0, 20);

            assertThat(response.histories()).hasSize(1);
            assertThat(response.histories().get(0).loginStatus()).isEqualTo("FAILED");
            // 저장된 기기 이름이 없던 행은 User-Agent 로 만든다
            assertThat(response.histories().get(0).deviceName()).isEqualTo("Safari · iPhone");
            assertThat(response.recentFailedCount()).isEqualTo(4L);
            assertThat(response.retentionDays()).isEqualTo(90);

            ArgumentCaptor<LocalDateTime> since = ArgumentCaptor.forClass(LocalDateTime.class);
            verify(loginHistoryRepository).countByStatusSince(eq(1L), eq(LoginStatus.FAILED), since.capture());
            assertThat(since.getValue()).isBetween(LocalDateTime.now().minusDays(7).minusMinutes(1),
                    LocalDateTime.now().minusDays(7).plusMinutes(1));
        }

        @Test
        @DisplayName("페이지 크기는 1~100 으로 맞춘다")
        void pageSizeClamped() {
            when(loginHistoryRepository
                    .findByMember_MemberIdAndLoginTimeGreaterThanEqualOrderByLoginTimeDescLoginHistoryIdDesc(
                            eq(1L), any(LocalDateTime.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of()));

            loginHistoryService.getLoginHistory(1L, 0, 500);

            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            verify(loginHistoryRepository)
                    .findByMember_MemberIdAndLoginTimeGreaterThanEqualOrderByLoginTimeDescLoginHistoryIdDesc(
                            eq(1L), any(LocalDateTime.class), pageable.capture());
            assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
        }
    }

    @Nested
    @DisplayName("보관 기간 정리")
    class PurgeExpiredHistory {

        @Test
        @DisplayName("90일 지난 기록을 지운다 (살아 있는 세션 조건은 쿼리가 거른다)")
        void purge() {
            when(loginHistoryRepository.deleteExpiredHistory(any(LocalDateTime.class), any(LocalDateTime.class)))
                    .thenReturn(3);

            int deleted = loginHistoryService.purgeExpiredHistory();

            assertThat(deleted).isEqualTo(3);
            ArgumentCaptor<LocalDateTime> before = ArgumentCaptor.forClass(LocalDateTime.class);
            verify(loginHistoryRepository).deleteExpiredHistory(before.capture(), any(LocalDateTime.class));
            assertThat(before.getValue()).isBefore(LocalDateTime.now().minusDays(89));
        }
    }
}
