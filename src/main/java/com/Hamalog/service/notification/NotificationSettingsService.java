package com.Hamalog.service.notification;

import com.Hamalog.domain.events.DomainEventPublisher;
import com.Hamalog.domain.events.notification.NotificationSettingsUpdated;
import com.Hamalog.domain.member.Member;
import com.Hamalog.domain.notification.NotificationSettings;
import com.Hamalog.dto.notification.request.NotificationSettingsUpdateRequest;
import com.Hamalog.dto.notification.response.NotificationSettingsResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.member.MemberRepository;
import com.Hamalog.repository.notification.NotificationSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 설정 서비스
 *
 * 알림 발송은 앱의 기기 로컬 알림이 맡고, 서버는 회원의 여러 기기가 같은 설정을 쓰도록 값만 저장한다.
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
    private final DomainEventPublisher domainEventPublisher;

    /**
     * 알림 설정 조회
     * 설정이 없으면 기본값으로 만들어 저장한 뒤 반환한다 (저장이 있어 쓰기 트랜잭션).
     *
     * @throws CustomException 회원이 없는 경우 (MEMBER_NOT_FOUND)
     */
    @Transactional(rollbackFor = {Exception.class})
    public NotificationSettingsResponse getSettings(Long memberId) {
        return NotificationSettingsResponse.from(findOrCreateSettings(memberId));
    }

    /**
     * 알림 설정 부분 수정 — 요청에서 null 인 항목은 그대로 둔다.
     *
     * @throws CustomException 회원이 없는 경우 (MEMBER_NOT_FOUND)
     */
    @Transactional(rollbackFor = {Exception.class})
    public NotificationSettingsResponse updateSettings(Long memberId, NotificationSettingsUpdateRequest request) {
        // 1. 설정 조회 또는 생성
        NotificationSettings settings = findOrCreateSettings(memberId);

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

        // 4. 도메인 이벤트 발행 (이벤트 저장소·감사 로그)
        Member member = saved.getMember();
        domainEventPublisher.publish(new NotificationSettingsUpdated(saved, memberId, member.getLoginId()));
        log.debug("Published NotificationSettingsUpdated event for memberId: {}", memberId);

        return NotificationSettingsResponse.from(saved);
    }

    private NotificationSettings findOrCreateSettings(Long memberId) {
        return notificationSettingsRepository.findByMember_MemberId(memberId)
                .orElseGet(() -> createDefaultSettings(memberId));
    }

    private NotificationSettings createDefaultSettings(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        return notificationSettingsRepository.save(new NotificationSettings(member));
    }
}
