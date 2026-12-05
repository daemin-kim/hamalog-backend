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
@ToString(exclude = {"password"})
public class Member {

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

    // 이름·휴대폰·생년월일은 이메일 가입에서만 필수 (SignupRequest 에서 검증). 소셜(Google, 예전 카카오·Apple) 가입자는
    // 휴대폰·생년월일을 받지 않으므로 null, 이름은 소셜 계정이 준 값이 있을 때만.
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

    /** 소셜 계정이 준 연락 이메일 (Google 계정 이메일, 예전 Apple 은 '이메일 가리기' 주소일 수 있음). 이메일 가입은 loginId 가 이메일이라 null */
    @Column(name = "email", length = 255)
    private String email;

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
     * 소셜 로그인이 준 이름·이메일을 비어 있을 때만 채운다.
     * 사용자가 앱에서 고친 이름을 다음 로그인 값으로 덮어쓰지 않는다.
     */
    public void fillSocialProfileIfAbsent(String name, String email) {
        if (this.name == null && name != null && !name.isBlank()) {
            this.name = name;
        }
        if (this.email == null && email != null && !email.isBlank()) {
            this.email = email;
        }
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
