package com.Hamalog.domain.member;

import com.Hamalog.security.encryption.EncryptedLocalDateConverter;
import com.Hamalog.security.encryption.EncryptedStringConverter;
import com.Hamalog.validation.MaxGraphemes;
import com.Hamalog.validation.ValidNickname;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.*;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EqualsAndHashCode(of = "memberId")
@ToString(exclude = {"password", "appleRefreshToken"})
public class Member {

    /** 2026-11 이전 카카오 가입자에게 넣던 가짜 값 ({@link #normalizeKakaoAccount()} 에서 정리) */
    private static final String LEGACY_KAKAO_PLACEHOLDER_PHONE = "01012345678";
    private static final LocalDate LEGACY_KAKAO_PLACEHOLDER_BIRTH = LocalDate.of(2000, 1, 1);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "login_id", length = 100, nullable = false, unique = true)
    @Email(message = "{member.loginId.email}")
    private String loginId;

    @Column(nullable = false, length = 60)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 10)
    @Builder.Default
    private AccountType accountType = AccountType.EMAIL;

    // 이름·휴대폰·생년월일은 이메일 가입에서만 필수 (SignupRequest 에서 검증). 카카오 가입자는 받지 않으므로 null.
    // 한도는 보이는 글자 15자 (MaxGraphemes), 컬럼은 그 최악 길이 15 × 8 (TextLength, V31)
    @Column(length = 120)
    @MaxGraphemes(value = 15, message = "{member.name.size}")
    private String name;

    @Column(name = "phone_number", length = 255)
    @Pattern(regexp = "^010\\d{8}$", message = "{member.phoneNumber.pattern}")
    @Convert(converter = EncryptedStringConverter.class)
    private String phoneNumber;

    @Column(name = "nickname", length = 10, nullable = false)
    @ValidNickname
    @MaxGraphemes(value = 10, message = "{member.nickname.size}")
    private String nickName;

    @Column(name = "birthday", length = 255)
    @Convert(converter = EncryptedLocalDateConverter.class)
    private LocalDate birth;

    /** 소셜 계정이 준 연락 이메일 (Apple 은 '이메일 가리기' 주소일 수 있음). 이메일 가입은 loginId 가 이메일이라 null */
    @Column(name = "email", length = 255)
    private String email;

    /** Apple 이 이메일 전달 중단(email-disabled)을 알린 시각. null 이면 정상 */
    @Column(name = "email_disabled_at")
    private LocalDateTime emailDisabledAt;

    /** 탈퇴 시 폐기할 Apple refresh token (authorizationCode 교환 결과, 암호화 저장) */
    @Column(name = "apple_refresh_token", length = 1024)
    @Convert(converter = EncryptedStringConverter.class)
    private String appleRefreshToken;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "deletion_requested_at")
    private LocalDateTime deletionRequestedAt;

    @Column(name = "deletion_due_at")
    private LocalDateTime deletionDueAt;

    @Column(name = "deletion_scheduled", nullable = false)
    private boolean deletionScheduled;

    @Version
    @Column(name = "version")
    private Long version;

    /**
     * 프로필 정보 수정 - null 인 값은 그대로 둔다. 휴대폰 번호는 빈 문자열이면 지운다 (선택 항목, 디자인 Y29 ✕).
     */
    public void updateProfile(String name, String nickName, String phoneNumber, LocalDate birth) {
        if (name != null) {
            this.name = name;
        }
        if (nickName != null) {
            this.nickName = nickName;
        }
        if (phoneNumber != null) {
            this.phoneNumber = phoneNumber.isBlank() ? null : phoneNumber;
        }
        if (birth != null) {
            this.birth = birth;
        }
    }

    /**
     * 비밀번호 변경
     */
    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
    }

    /**
     * 카카오 계정 정보 정리 (카카오 로그인 때마다 호출, 여러 번 불러도 결과가 같다)
     *
     * <p>2026-11 이전에 만들어진 카카오 회원에는 계정 종류 컬럼이 없었고, 필수값을 채우려고
     * 가짜 전화번호(01012345678)·생년월일(2000-01-01)과 닉네임을 복사한 이름이 들어 있다.
     * 가짜 값이 그대로 남아 있으면 셋 다 지운다 (실제 값으로 바꾼 회원은 건드리지 않는다).
     */
    public void normalizeKakaoAccount() {
        this.accountType = AccountType.KAKAO;
        if (LEGACY_KAKAO_PLACEHOLDER_PHONE.equals(phoneNumber) && LEGACY_KAKAO_PLACEHOLDER_BIRTH.equals(birth)) {
            this.name = null;
            this.phoneNumber = null;
            this.birth = null;
        }
    }

    /**
     * 소셜 로그인이 준 이름·이메일을 비어 있을 때만 채운다.
     * Apple 은 이름·이메일을 첫 인증에만 주므로 이후 요청 값으로 덮어쓰지 않는다.
     */
    public void fillSocialProfileIfAbsent(String name, String email) {
        if (this.name == null && name != null && !name.isBlank()) {
            this.name = name;
        }
        if (this.email == null && email != null && !email.isBlank()) {
            this.email = email;
        }
    }

    /**
     * Apple 이메일 전달 상태 변경 (email-disabled / email-enabled 알림)
     */
    public void updateEmailDelivery(boolean enabled, LocalDateTime now) {
        this.emailDisabledAt = enabled ? null : now;
    }

    public void updateAppleRefreshToken(String appleRefreshToken) {
        this.appleRefreshToken = appleRefreshToken;
    }

    public boolean isDeletionScheduled() {
        return deletionScheduled;
    }

    public void scheduleDeletion(LocalDateTime now, int daysUntilDeletion) {
        if (deletionScheduled) {
            return;
        }
        this.deletionScheduled = true;
        this.deletionRequestedAt = now;
        this.deletionDueAt = now.plusDays(daysUntilDeletion);
    }

    /**
     * 탈퇴 예약 취소 (유예 기간 중 본인 확인을 마친 회원이 복구를 요청했을 때)
     */
    public void cancelDeletion() {
        this.deletionScheduled = false;
        this.deletionRequestedAt = null;
        this.deletionDueAt = null;
    }
}
