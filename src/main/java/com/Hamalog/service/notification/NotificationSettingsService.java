package com.Hamalog.service.notification;

import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.notification.NotificationSettings;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import com.Hamalog.service.common.TransactionRunner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 설정 서비스
 *
 * 알림 발송은 앱의 기기 로컬 알림이 맡고, 서버는 회원의 여러 기기가 같은 설정을 쓰도록 값만 저장한다.
 *
 * <p>설정 행은 처음 조회·수정할 때 만든다. 앱이 여러 화면에서 동시에 처음 조회하면 둘 다 "없음" 을 보고 만들다
 * 한쪽이 유니크 위반(409)이 됐다 → 만들기·다시 읽기를 각자 새 트랜잭션에서 한다 ({@link TransactionRunner#findOrCreate}).
 *
 * @see NotificationSettings
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class NotificationSettingsService {

    private final NotificationSettingsRepository notificationSettingsRepository;
    private final MemberRepository memberRepository;
    private final TransactionRunner transactionRunner;

    /**
     * 알림 설정 조회
     * 설정이 없으면 기본값으로 만들어 저장한 뒤 반환한다. 동시 첫 조회도 모두 같은 설정을 받는다 (409 없음).
     *
     * @throws CustomException 회원이 없는 경우 (MEMBER_NOT_FOUND)
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public NotificationSettingsResponse getSettings(Long memberId) {
        return ensureSettings(memberId);
    }

    /**
     * 알림 설정 부분 수정 — 요청에서 null 인 항목은 그대로 둔다.
     * 설정 행이 없으면 먼저 만든 뒤(별도 트랜잭션) 새 트랜잭션에서 고친다.
     *
     * @throws CustomException 회원이 없는 경우 (MEMBER_NOT_FOUND)
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public NotificationSettingsResponse updateSettings(Long memberId, NotificationSettingsUpdateRequest request) {
        ensureSettings(memberId);
        return transactionRunner.write(() -> applyUpdate(memberId, request));
    }

    private NotificationSettingsResponse applyUpdate(Long memberId, NotificationSettingsUpdateRequest request) {
        // 1. 설정 조회 (ensureSettings 가 만들어 둠)
        NotificationSettings settings = notificationSettingsRepository.findByMember_MemberId(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.NOTIFICATION_SETTINGS_NOT_FOUND));

        // 2. 설정 업데이트
        settings.updateSettings(
                request.doseAlarmEnabled(),
                request.medicationReminderEnabled(),
                request.showMedicationName(),
                request.diaryReminderEnabled(),
                request.diaryReminderTime(),
                request.symptomReminderEnabled(),
                request.symptomReminderTime(),
                request.sleepReminderEnabled(),
                request.sleepReminderTime()
        );

        // 3. 저장
        NotificationSettings saved = notificationSettingsRepository.save(settings);
        log.info("알림 설정 업데이트 완료: memberId={}", memberId);

        return NotificationSettingsResponse.from(saved);
    }

    /**
     * 설정이 있으면 읽고 없으면 기본값으로 만든다 (동시에 먼저 만든 요청이 있으면 그 행을 다시 읽음)
     */
    private NotificationSettingsResponse ensureSettings(Long memberId) {
        return transactionRunner.findOrCreate(
                () -> notificationSettingsRepository.findByMember_MemberId(memberId).map(NotificationSettingsResponse::from),
                () -> NotificationSettingsResponse.from(createDefaultSettings(memberId)));
    }

    private NotificationSettings createDefaultSettings(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        // flush 로 유니크 위반을 여기서 드러낸다 (커밋 때가 아니라)
        return notificationSettingsRepository.saveAndFlush(new NotificationSettings(member));
    }
}
