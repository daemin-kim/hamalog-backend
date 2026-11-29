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
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 설정 서비스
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
     * 설정이 없으면 기본값으로 생성하여 반환
     */
    @Cacheable(value = "notificationSettings", key = "#memberId")
    public NotificationSettingsResponse getSettings(Long memberId) {
        NotificationSettings settings = notificationSettingsRepository.findByMember_MemberId(memberId)
                .orElseGet(() -> createDefaultSettings(memberId));

        return NotificationSettingsResponse.from(settings);
    }

    /**
     * 기본 알림 설정 생성
     */
    @Transactional(rollbackFor = {Exception.class})
    public NotificationSettings createDefaultSettings(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));

        NotificationSettings settings = new NotificationSettings(member);
        return notificationSettingsRepository.save(settings);
    }

    /**
     * 알림 설정 수정
     */
    @Transactional(rollbackFor = {Exception.class})
    @CacheEvict(value = "notificationSettings", key = "#memberId")
    public NotificationSettingsResponse updateSettings(Long memberId, NotificationSettingsUpdateRequest request) {
        // 1. 설정 조회 또는 생성
        NotificationSettings settings = notificationSettingsRepository.findByMember_MemberId(memberId)
                .orElseGet(() -> createDefaultSettings(memberId));

        // 2. 설정 업데이트
        settings.updateSettings(
                request.pushEnabled(),
                request.medicationReminderEnabled(),
                request.medicationReminderMinutesBefore(),
                request.diaryReminderEnabled(),
                request.diaryReminderTime(),
                request.quietHoursEnabled(),
                request.quietHoursStart(),
                request.quietHoursEnd()
        );

        // 3. 저장 및 응답 반환
        NotificationSettings saved = notificationSettingsRepository.save(settings);
        log.info("알림 설정 업데이트 완료: memberId={}", memberId);

        // 4. 도메인 이벤트 발행
        Member member = settings.getMember();
        NotificationSettingsUpdated event = new NotificationSettingsUpdated(
                saved.getNotificationSettingsId(),
                memberId,
                member.getLoginId(),
                saved.isPushEnabled(),
                saved.isMedicationReminderEnabled(),
                saved.getMedicationReminderMinutesBefore(),
                saved.isDiaryReminderEnabled(),
                saved.getDiaryReminderTime(),
                saved.isQuietHoursEnabled(),
                saved.getQuietHoursStart(),
                saved.getQuietHoursEnd()
        );
        domainEventPublisher.publish(event);
        log.debug("Published NotificationSettingsUpdated event for memberId: {}", memberId);

        return NotificationSettingsResponse.from(saved);
    }
}
