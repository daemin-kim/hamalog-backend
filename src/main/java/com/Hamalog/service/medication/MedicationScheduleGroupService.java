package com.Hamalog.service.medication;

import com.Hamalog.domain.medication.MedicationGroupColor;
import com.Hamalog.domain.medication.MedicationSchedule;
import com.Hamalog.domain.medication.MedicationScheduleGroup;
import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.medication.projection.GroupScheduleCountProjection;
import com.Hamalog.dto.medication.projection.ScheduleGroupProjection;
import com.Hamalog.dto.medication.request.MedicationScheduleGroupCreateRequest;
import com.Hamalog.dto.medication.request.MedicationScheduleGroupUpdateRequest;
import com.Hamalog.dto.medication.response.MedicationScheduleGroupResponse;
import com.Hamalog.dto.medication.response.MedicationScheduleResponse;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.repository.medication.MedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleMedicationScheduleGroupRepository;
import com.Hamalog.repository.medication.MedicationScheduleRepository;
import com.Hamalog.repository.member.MemberRepository;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복약 그룹 서비스 (gaps G-I5·G-I6·G-I8)
 *
 * <p>그룹 = 사용자가 약에 붙이는 이름표 ("영양제", "정신과 약"). 한 약(스케줄)은 그룹 0~1개.
 * 내 약만 내 그룹에 넣을 수 있다 (남의 약 403, 남의·없는 그룹 404).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class MedicationScheduleGroupService {

    private final MedicationScheduleGroupRepository groupRepository;
    private final MedicationScheduleMedicationScheduleGroupRepository linkRepository;
    private final MedicationScheduleRepository scheduleRepository;
    private final MemberRepository memberRepository;

    /**
     * 그룹 목록 조회 (약 개수 포함, 쿼리 2번)
     */
    public List<MedicationScheduleGroupResponse> getGroups(Long memberId) {
        List<MedicationScheduleGroup> groups = groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId);
        Map<Long, GroupScheduleCountProjection> counts = countsByGroup(memberId);
        return groups.stream()
                .map(group -> toResponse(group, counts.get(group.getMedicationScheduleGroupId())))
                .toList();
    }

    /**
     * 그룹 상세 조회
     */
    public MedicationScheduleGroupResponse getGroup(Long memberId, Long groupId) {
        return toResponse(memberId, findOwnedGroup(memberId, groupId));
    }

    /**
     * 그룹 생성. 색을 생략하면 아직 안 쓴(가장 적게 쓴) 색을 팔레트 순서로 고른다.
     * scheduleIds 를 주면 그 약들을 이 그룹으로 옮긴다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationScheduleGroupResponse createGroup(Long memberId, MedicationScheduleGroupCreateRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));

        if (groupRepository.existsByMember_MemberIdAndName(memberId, request.name())) {
            throw new CustomException(ErrorCode.DUPLICATE_GROUP_NAME);
        }

        MedicationGroupColor color = request.color() != null ? request.color() : pickUnusedColor(memberId);
        MedicationScheduleGroup group = saveCheckingName(() -> groupRepository.saveAndFlush(MedicationScheduleGroup.builder()
                .member(member)
                .name(request.name())
                .description(request.description())
                .color(color)
                .build()));

        if (request.scheduleIds() != null) {
            replaceSchedules(memberId, group, request.scheduleIds());
            groupRepository.flush();
        }
        log.info("복약 그룹 생성 - memberId: {}, groupId: {}", memberId, group.getMedicationScheduleGroupId());
        return toResponse(memberId, group);
    }

    /**
     * 그룹 수정. null 인 필드는 그대로. scheduleIds 를 주면 그룹의 약 구성을 그 목록으로 바꾼다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationScheduleGroupResponse updateGroup(Long memberId, Long groupId, MedicationScheduleGroupUpdateRequest request) {
        MedicationScheduleGroup group = findOwnedGroup(memberId, groupId);

        String newName = request.name() != null ? request.name() : group.getName();
        String newDescription = request.description() != null ? request.description() : group.getDescription();
        MedicationGroupColor newColor = request.color() != null ? request.color() : group.getColor();

        // 자기 행은 빼고 찾는다 - DB 비교 규칙(대소문자·악센트 무시)으로 "vitamin" → "Vitamin" 이 자기 자신과 겹쳐 409 였다
        if (!newName.equals(group.getName()) && groupRepository
                .existsByMember_MemberIdAndNameAndMedicationScheduleGroupIdNot(memberId, newName, groupId)) {
            throw new CustomException(ErrorCode.DUPLICATE_GROUP_NAME);
        }

        group.update(newName, newDescription, newColor);
        saveCheckingName(() -> groupRepository.saveAndFlush(group));
        if (request.scheduleIds() != null) {
            replaceSchedules(memberId, group, request.scheduleIds());
            groupRepository.flush();
        }
        log.info("복약 그룹 수정 - memberId: {}, groupId: {}", memberId, groupId);
        return toResponse(memberId, group);
    }

    /**
     * 그룹 삭제. 약은 지워지지 않고 그룹에서만 빠진다.
     */
    @Transactional(rollbackFor = {Exception.class})
    public void deleteGroup(Long memberId, Long groupId) {
        MedicationScheduleGroup group = findOwnedGroup(memberId, groupId);
        groupRepository.delete(group);
        log.info("복약 그룹 삭제 - memberId: {}, groupId: {}", memberId, groupId);
    }

    /**
     * 약 하나의 그룹 지정 (PUT /medication-schedule/{id}/group). groupId 가 null 이면 그룹에서 뺀다.
     * 다른 그룹에 있던 약은 옮겨진다 (0~1개).
     *
     * @throws CustomException MEDICATION_SCHEDULE_NOT_FOUND(404), FORBIDDEN(남의 약, 403),
     *                         MEDICATION_GROUP_NOT_FOUND(없거나 남의 그룹, 404)
     */
    @Transactional(rollbackFor = {Exception.class})
    public MedicationScheduleResponse assignGroup(Long memberId, Long scheduleId, Long groupId) {
        MedicationSchedule schedule = findOwnedSchedules(memberId, List.of(scheduleId)).get(0);
        MedicationScheduleGroup group = groupId != null ? findOwnedGroup(memberId, groupId) : null;

        if (group != null && group.containsSchedule(scheduleId)) {
            return MedicationScheduleResponse.from(schedule, summaryOf(scheduleId, group));
        }
        linkRepository.deleteByScheduleId(scheduleId);
        if (group == null) {
            log.info("약 그룹 해제 - memberId: {}, scheduleId: {}", memberId, scheduleId);
            return MedicationScheduleResponse.from(schedule, null);
        }
        group.addSchedule(schedule);
        log.info("약 그룹 지정 - memberId: {}, scheduleId: {}, groupId: {}", memberId, scheduleId, groupId);
        return MedicationScheduleResponse.from(schedule, summaryOf(scheduleId, group));
    }

    /**
     * 스케줄들의 그룹 (스케줄 목록 응답용, 쿼리 1번). 그룹 없는 스케줄은 map 에 없다.
     */
    public Map<Long, ScheduleGroupProjection> findGroupsBySchedules(Collection<Long> scheduleIds) {
        if (scheduleIds.isEmpty()) {
            return Map.of();
        }
        return linkRepository.findGroupsByScheduleIds(scheduleIds).stream()
                .collect(Collectors.toMap(ScheduleGroupProjection::scheduleId, Function.identity(), (first, ignored) -> first));
    }

    /** 스케줄 하나의 그룹 (없으면 null) */
    public ScheduleGroupProjection findGroupOfSchedule(Long scheduleId) {
        return findGroupsBySchedules(List.of(scheduleId)).get(scheduleId);
    }

    // ========== 내부 ==========

    /**
     * 그룹 저장 - 같은 이름을 거의 동시에 만들거나 바꾸면 위의 이름 확인을 둘 다 통과하므로,
     * 회원별 이름 유니크 제약(V23) 위반도 409 DUPLICATE_GROUP_NAME 으로 응답한다 (예전에는 같은 이름이 둘 생겼다).
     */
    private MedicationScheduleGroup saveCheckingName(java.util.function.Supplier<MedicationScheduleGroup> save) {
        try {
            return save.get();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            if (com.Hamalog.exception.DataIntegrityViolations.isUniqueViolation(e)) {
                throw new CustomException(ErrorCode.DUPLICATE_GROUP_NAME);
            }
            throw e;
        }
    }

    /** 그룹의 약 구성을 scheduleIds 로 바꾼다 (빠진 약은 그룹에서 빼고, 다른 그룹 약은 옮겨 온다) */
    private void replaceSchedules(Long memberId, MedicationScheduleGroup group, List<Long> scheduleIds) {
        Set<Long> wanted = new HashSet<>(scheduleIds);
        List<MedicationSchedule> schedules = findOwnedSchedules(memberId, wanted);

        group.getScheduleLinksReadOnly().stream()
                .map(link -> link.getMedicationScheduleId())
                .filter(id -> !wanted.contains(id))
                .toList()
                .forEach(group::removeSchedule);

        if (!wanted.isEmpty()) {
            linkRepository.deleteByScheduleIdsOutsideGroup(wanted, group.getMedicationScheduleGroupId());
        }
        schedules.forEach(group::addSchedule);
    }

    /**
     * 내 약인지 확인하며 조회 (없으면 404, 남의 약이면 403). 순서는 보장하지 않는다.
     */
    private List<MedicationSchedule> findOwnedSchedules(Long memberId, Collection<Long> scheduleIds) {
        if (scheduleIds.isEmpty()) {
            return List.of();
        }
        List<MedicationSchedule> schedules = scheduleRepository.findAllById(scheduleIds);
        if (schedules.size() != new HashSet<>(scheduleIds).size()) {
            throw new CustomException(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
        }
        boolean allMine = schedules.stream().allMatch(schedule -> schedule.getMember().getMemberId().equals(memberId));
        if (!allMine) {
            log.warn("[SECURITY] 남의 약을 그룹에 넣으려는 요청 - memberId: {}, scheduleIds: {}", memberId, scheduleIds);
            throw new CustomException(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND); // 없는 약과 같게 404
        }
        return schedules;
    }

    private MedicationScheduleGroup findOwnedGroup(Long memberId, Long groupId) {
        return groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(groupId, memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEDICATION_GROUP_NOT_FOUND));
    }

    private MedicationGroupColor pickUnusedColor(Long memberId) {
        Map<MedicationGroupColor, Long> usage = new EnumMap<>(MedicationGroupColor.class);
        groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(memberId)
                .forEach(group -> usage.merge(group.getColor(), 1L, Long::sum));
        return Arrays.stream(MedicationGroupColor.values())
                .min(Comparator.comparingLong(color -> usage.getOrDefault(color, 0L)))
                .orElse(MedicationGroupColor.BLUE);
    }

    private Map<Long, GroupScheduleCountProjection> countsByGroup(Long memberId) {
        return linkRepository.countSchedulesByMemberId(memberId).stream()
                .collect(Collectors.toMap(GroupScheduleCountProjection::groupId, Function.identity()));
    }

    private MedicationScheduleGroupResponse toResponse(Long memberId, MedicationScheduleGroup group) {
        return toResponse(group, countsByGroup(memberId).get(group.getMedicationScheduleGroupId()));
    }

    private static MedicationScheduleGroupResponse toResponse(MedicationScheduleGroup group, GroupScheduleCountProjection count) {
        long total = count != null && count.scheduleCount() != null ? count.scheduleCount() : 0L;
        long active = count != null && count.activeScheduleCount() != null ? count.activeScheduleCount() : 0L;
        return MedicationScheduleGroupResponse.from(group, total, active);
    }

    private static ScheduleGroupProjection summaryOf(Long scheduleId, MedicationScheduleGroup group) {
        return new ScheduleGroupProjection(scheduleId, group.getMedicationScheduleGroupId(), group.getName(), group.getColor());
    }
}
