package com.Hamalog.service.auth;

import com.Hamalog.repository.diary.MoodDiaryRepository;
import com.Hamalog.repository.medication.MedicationRecordRepository;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.medication.MedicationTimeRepository;
import com.Hamalog.repository.member.MemberConsentRepository;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.repository.security.LoginHistoryRepository;
import com.Hamalog.repository.security.RefreshTokenRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecentHideRepository;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.Hamalog.repository.sleep.SleepRecordRepository;
import com.Hamalog.service.hama.HamaMemberDataService;
import com.Hamalog.service.medication.FileStorageService;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 한 명의 모든 데이터를 지우고 회원 행까지 삭제 (탈퇴 유예 30일이 지난 뒤)
 *
 * <p>대량 DELETE(JPQL)는 DB 의 ON DELETE CASCADE 나 JPA cascade 를 타지 않으므로 FK 를 가진 쪽부터 지운다.
 * 운영 DB 는 Flyway 를 끄고 ddl-auto 로 만든 테이블이라 FK 에 CASCADE 가 없을 수 있다 — 예전에는
 * 로그인한 적 있는 회원(refresh_tokens·login_history 행이 있음)이나 복용 시각이 있는 회원이 지워지지 않았다.
 *
 * <p>회원마다 따로 커밋한다 (한 명이 실패해도 다른 회원 삭제가 같이 롤백되지 않게) — 트랜잭션 없는 스케줄러가
 * 회원마다 이 메서드를 부르므로 호출마다 새 트랜잭션이 된다.
 * 회원을 참조하는 테이블을 새로 만들면 여기에 삭제를 더한다.
 *
 * <p>약 사진 파일도 지운다 (개인 건강 정보). 스케줄을 지우기 전에 경로를 모아 두고, 삭제가 커밋된 뒤에 파일을 지운다
 * (롤백되면 파일은 그대로). 예전에는 DB 행만 지워 사진 파일이 디스크에 영원히 남았다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MemberDataPurgeService {

    private final MemberRepository memberRepository;
    // 로그인 세션
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginHistoryRepository loginHistoryRepository;
    // 알림 설정·약관
    private final NotificationSettingsRepository notificationSettingsRepository;
    private final MemberConsentRepository memberConsentRepository;
    // 하마씨
    private final HamaMemberDataService hamaMemberDataService;
    // 증상·수면·마음
    private final SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;
    private final SideEffectRecordRepository sideEffectRecordRepository;
    private final SideEffectRecentHideRepository sideEffectRecentHideRepository;
    private final SideEffectRepository sideEffectRepository;
    private final SleepRecordRepository sleepRecordRepository;
    private final MoodDiaryRepository moodDiaryRepository;
    // 복약
    private final MedicationScheduleMedicationScheduleGroupRepository scheduleGroupLinkRepository;
    private final MedicationScheduleGroupRepository medicationScheduleGroupRepository;
    private final MedicationRecordRepository medicationRecordRepository;
    private final MedicationTimeRepository medicationTimeRepository;
    private final MedicationScheduleRepository medicationScheduleRepository;
    // 약 사진 파일
    private final FileStorageService fileStorageService;

    /**
     * 스케줄러용: 회원 행을 잠그고 <b>아직 탈퇴 예약 중이고 삭제 예정 시각이 지났을 때만</b> 지운다.
     * 스케줄러가 대상 목록을 뽑은 뒤 그 회원이 탈퇴를 취소(POST /auth/account/restore)했으면 지우지 않는다
     * (탈퇴 취소도 같은 행을 잠그고 읽으므로 둘은 차례로 실행된다).
     *
     * @return 삭제했으면 true
     */
    @Transactional(rollbackFor = {Exception.class})
    public boolean purgeIfStillDue(Long memberId, LocalDateTime now) {
        var member = memberRepository.findByIdForUpdate(memberId).orElse(null);
        if (member == null || !member.isDeletionScheduled() || member.getDeletionDueAt() == null
                || member.getDeletionDueAt().isAfter(now)) {
            log.info("[DELETION] 탈퇴가 취소됐거나 아직 예정 시각 전이라 건너뜀 - memberId: {}", memberId);
            return false;
        }
        return purge(memberId);
    }

    /**
     * @return 삭제했으면 true (이미 없는 회원이면 false)
     */
    @Transactional(rollbackFor = {Exception.class})
    public boolean purge(Long memberId) {
        var member = memberRepository.findById(memberId).orElse(null);
        if (member == null) {
            return false;
        }

        // 1. 로그인 세션 (refresh token → 로그인 기록)
        refreshTokenRepository.deleteByMemberId(memberId);
        loginHistoryRepository.deleteByMemberId(memberId);

        // 2. 알림 설정·약관 동의 (FCM 기기 토큰은 서버 푸시 제거로 테이블째 없음 — V18)
        notificationSettingsRepository.deleteByMember_MemberId(memberId);
        memberConsentRepository.deleteByMemberId(memberId);

        // 3. 하마씨: 지갑 · 코인 내역 · 미션 · 아이템 · 착용 · 구매
        hamaMemberDataService.deleteAllByMemberId(memberId);

        // 4. 증상: 기록 항목 → 기록(약 연결 포함) → 최근 숨김 → 직접 입력 증상
        sideEffectSideEffectRecordRepository.deleteByMemberId(memberId);
        sideEffectRecordRepository.deleteByMemberId(memberId);
        sideEffectRecentHideRepository.deleteByMemberId(memberId);
        sideEffectRepository.deleteByMemberId(memberId);

        // 5. 수면·마음 일기
        sleepRecordRepository.deleteByMemberId(memberId);
        moodDiaryRepository.deleteByMember_MemberId(memberId);

        // 6. 복약: 그룹 연결 → 그룹 → 복약 기록 → 복용 시각 → 스케줄
        scheduleGroupLinkRepository.deleteByMemberId(memberId);
        medicationScheduleGroupRepository.deleteByMemberId(memberId);
        // 엔티티로 올리면 지운 회원을 참조한 채 남아 flush 때 TransientObjectException 이 나므로 ID 만 조회한다
        List<Long> scheduleIds = medicationScheduleRepository.findIdsByMemberId(memberId);
        List<String> imagePaths = medicationScheduleRepository.findImagePathsByMemberId(memberId);
        if (!scheduleIds.isEmpty()) {
            medicationRecordRepository.deleteByScheduleIds(scheduleIds);
            medicationTimeRepository.deleteByScheduleIds(scheduleIds);
        }
        medicationScheduleRepository.deleteByMemberId(memberId);
        // 약 사진 파일 (커밋 후)
        imagePaths.forEach(fileStorageService::deleteAfterCommit);

        // 7. 회원
        memberRepository.delete(member);
        log.debug("[DELETION] Member data purged - memberId: {}", memberId);
        return true;
    }
}
