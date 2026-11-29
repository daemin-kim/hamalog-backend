package com.Hamalog.service.oauth2;

import com.Hamalog.domain.member.AccountType;
import com.Hamalog.domain.member.Member;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.StatusCustomException;
import com.Hamalog.logging.SensitiveDataMasker;
import com.Hamalog.repository.member.MemberRepository;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 소셜(카카오·Apple) 회원 찾기·만들기 공통 규칙
 *
 * <ul>
 *   <li><b>남의 계정을 이어받지 않는다</b>: 같은 내부 loginId 의 회원이 있어도 계정 종류가 그 소셜 종류가 아니거나
 *       비밀번호가 {@value #OAUTH2_PASSWORD_MARKER} 표식이 아니면(= 비밀번호로 로그인할 수 있는 계정) 409 SOCIAL_ACCOUNT_CONFLICT.
 *       예전에는 공격자가 {@code kakao_<id>@oauth2.internal} 로 미리 이메일 가입해 두면 피해자의 첫 카카오 로그인이
 *       그 계정(공격자가 비밀번호를 앎)으로 이어졌다. DB 정렬 규칙이 대소문자만 다른 회원을 돌려줘도 같은 이유로 거절한다.</li>
 *   <li><b>첫 로그인 동시 요청</b>: 조회 → 저장 → 다시 조회를 각각 짧은 트랜잭션으로 한다. 저장이 유니크 제약(login_id)에
 *       걸리면 다른 요청이 먼저 커밋한 것이므로, 새 트랜잭션에서 다시 읽어 그 회원을 쓴다. 두 요청 모두 같은 회원으로 로그인된다.
 *       (한 트랜잭션 안에서 저장이 실패하면 영속성 컨텍스트를 더 쓸 수 없고, MySQL REPEATABLE READ 의 일반 SELECT 는
 *       트랜잭션 시작 시점 스냅샷이라 방금 커밋된 행을 못 본다. 커넥션을 쥔 채 REQUIRES_NEW 를 열면 동시 요청이 몰릴 때
 *       커넥션 풀이 바닥나 서로 기다리므로 그것도 쓰지 않는다.)</li>
 * </ul>
 * 호출하는 쪽은 트랜잭션 밖이어야 각 단계가 따로 커밋된다 (카카오·Apple 서비스의 findOrCreate 는 트랜잭션을 열지 않는다).
 */
@Slf4j
@Component
public class SocialMemberResolver {

    /** 비밀번호 로그인을 막는 표식. BCrypt 해시 형식이 아니라 어떤 비밀번호와도 일치하지 않는다. */
    public static final String OAUTH2_PASSWORD_MARKER = "{oauth2}";

    private final MemberRepository memberRepository;
    private final TransactionTemplate transaction;

    public SocialMemberResolver(MemberRepository memberRepository, PlatformTransactionManager transactionManager) {
        this.memberRepository = memberRepository;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * 소셜 회원을 찾고, 없으면 만든다.
     *
     * @param loginId     소셜 내부 loginId
     * @param accountType 기대하는 계정 종류 (KAKAO / APPLE)
     * @param newMember   없을 때 저장할 회원
     * @param onAdopted   이어받은 회원에 적용할 변경 (같은 트랜잭션에서 저장된다)
     * @return 이 소셜 계정의 회원
     * @throws StatusCustomException 409 SOCIAL_ACCOUNT_CONFLICT (이어받을 수 없는 기존 계정)
     */
    public Member findOrCreate(
            String loginId, AccountType accountType, Supplier<Member> newMember, Consumer<Member> onAdopted) {
        if (!memberRepository.existsByLoginId(loginId)) {
            insert(newMember.get(), loginId);
        }
        return transaction.execute(status -> {
            Member member = memberRepository.findByLoginId(loginId)
                    .orElseThrow(() -> new IllegalStateException("소셜 회원을 저장했지만 다시 읽지 못했습니다"));
            verifyAdoptable(member, loginId, accountType);
            onAdopted.accept(member);
            return member;
        });
    }

    private void insert(Member member, String loginId) {
        try {
            transaction.executeWithoutResult(status -> memberRepository.saveAndFlush(member));
            log.info("[{}] 새 소셜 회원 생성 - loginId: {}", member.getAccountType(), SensitiveDataMasker.maskEmail(loginId));
        } catch (DataIntegrityViolationException e) {
            // 같은 소셜 계정의 첫 로그인이 동시에 들어와 다른 요청이 먼저 저장했다 → 그 회원을 다시 읽어 쓴다
            log.info("[{}] 첫 로그인 동시 요청 - 먼저 저장된 회원을 사용 - loginId: {}",
                    member.getAccountType(), SensitiveDataMasker.maskEmail(loginId));
        }
    }

    private void verifyAdoptable(Member member, String loginId, AccountType accountType) {
        boolean sameLoginId = loginId.equals(member.getLoginId());
        boolean socialAccount = member.getAccountType() == accountType;
        boolean passwordless = OAUTH2_PASSWORD_MARKER.equals(member.getPassword());
        if (!sameLoginId || !socialAccount || !passwordless) {
            log.warn("[SECURITY] 소셜 로그인이 이어받을 수 없는 계정 - memberId: {}, accountType: {}, sameLoginId: {}, "
                            + "passwordless: {}", SensitiveDataMasker.maskUserId(member.getMemberId()),
                    member.getAccountType(), sameLoginId, passwordless);
            throw new StatusCustomException(ErrorCode.SOCIAL_ACCOUNT_CONFLICT, HttpStatus.CONFLICT);
        }
    }
}
