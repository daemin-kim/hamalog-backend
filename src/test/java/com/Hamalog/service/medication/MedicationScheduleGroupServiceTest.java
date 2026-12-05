package com.Hamalog.service.medication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.Hamalog.domain.medication.AlarmType;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("MedicationScheduleGroupService 테스트")
class MedicationScheduleGroupServiceTest {

    @Mock
    private MedicationScheduleGroupRepository groupRepository;

    @Mock
    private MedicationScheduleMedicationScheduleGroupRepository linkRepository;

    @Mock
    private MedicationScheduleRepository scheduleRepository;

    @Mock
    private MemberRepository memberRepository;

    @InjectMocks
    private MedicationScheduleGroupService groupService;

    private Member me;
    private Member other;

    @BeforeEach
    void setUp() {
        me = Member.builder().memberId(1L).loginId("me@example.com").build();
        other = Member.builder().memberId(2L).loginId("other@example.com").build();
    }

    private MedicationScheduleGroup group(Long id, Member owner, String name, MedicationGroupColor color) {
        MedicationScheduleGroup group = MedicationScheduleGroup.builder()
                .member(owner).name(name).description(null).color(color).build();
        ReflectionTestUtils.setField(group, "medicationScheduleGroupId", id);
        return group;
    }

    private MedicationSchedule schedule(Long id, Member owner) {
        MedicationSchedule schedule = new MedicationSchedule(owner, "약" + id, null, null, null,
                LocalDate.of(2026, 11, 1), 30, 1, AlarmType.SOUND);
        ReflectionTestUtils.setField(schedule, "medicationScheduleId", id);
        return schedule;
    }

    @Nested
    @DisplayName("그룹 목록·상세")
    class Read {

        @Test
        @DisplayName("목록은 그룹마다 약 개수(전체·복용 중)를 쿼리 한 번으로 붙인다")
        void listWithCounts() {
            when(groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                    group(10L, me, "영양제", MedicationGroupColor.GREEN), group(11L, me, "정신과 약", MedicationGroupColor.BLUE)));
            when(linkRepository.countSchedulesByMemberId(1L))
                    .thenReturn(List.of(new GroupScheduleCountProjection(10L, 3L, 2L)));

            List<MedicationScheduleGroupResponse> result = groupService.getGroups(1L);

            assertThat(result).extracting(MedicationScheduleGroupResponse::scheduleCount).containsExactly(3L, 0L);
            assertThat(result).extracting(MedicationScheduleGroupResponse::activeScheduleCount).containsExactly(2L, 0L);
            assertThat(result.get(0).color()).isEqualTo(MedicationGroupColor.GREEN);
            verify(linkRepository, times(1)).countSchedulesByMemberId(1L);
        }

        @Test
        @DisplayName("남의 그룹·없는 그룹은 404 MEDICATION_GROUP_NOT_FOUND")
        void notFound() {
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(99L, 1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> groupService.getGroup(1L, 99L))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_GROUP_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("그룹 생성")
    class Create {

        @Test
        @DisplayName("색을 생략하면 아직 안 쓴 색을 팔레트 순서로 고른다")
        void autoAssignsUnusedColor() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
            when(groupRepository.findByMember_MemberIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                    group(10L, me, "a", MedicationGroupColor.RED), group(11L, me, "b", MedicationGroupColor.ORANGE)));
            when(groupRepository.saveAndFlush(any(MedicationScheduleGroup.class))).thenAnswer(inv -> inv.getArgument(0));

            MedicationScheduleGroupResponse result =
                    groupService.createGroup(1L, new MedicationScheduleGroupCreateRequest("영양제", null, null));

            assertThat(result.color()).isEqualTo(MedicationGroupColor.YELLOW);
        }

        @Test
        @DisplayName("중복 이름은 409 DUPLICATE_GROUP_NAME")
        void duplicateName() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
            when(groupRepository.existsByMember_MemberIdAndName(1L, "영양제")).thenReturn(true);

            assertThatThrownBy(() -> groupService.createGroup(1L,
                    new MedicationScheduleGroupCreateRequest("영양제", null, MedicationGroupColor.BLUE)))
                    .extracting("errorCode").isEqualTo(ErrorCode.DUPLICATE_GROUP_NAME);
        }

        @Test
        @DisplayName("이름 확인을 동시에 통과해도 유니크 제약 위반이면 409 DUPLICATE_GROUP_NAME (유니크 아닌 오류는 그대로)")
        void concurrentDuplicateName() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
            when(groupRepository.existsByMember_MemberIdAndName(1L, "영양제")).thenReturn(false);
            when(groupRepository.saveAndFlush(any(MedicationScheduleGroup.class))).thenThrow(
                    new org.springframework.dao.DataIntegrityViolationException("dup",
                            new java.sql.SQLIntegrityConstraintViolationException("Duplicate entry", "23000", 1062)));

            assertThatThrownBy(() -> groupService.createGroup(1L,
                    new MedicationScheduleGroupCreateRequest("영양제", null, MedicationGroupColor.BLUE)))
                    .extracting("errorCode").isEqualTo(ErrorCode.DUPLICATE_GROUP_NAME);
            verify(groupRepository, never()).save(any());
        }

        @Test
        @DisplayName("scheduleIds 를 주면 그 약들을 넣는다 (다른 그룹에 있던 약은 옮긴다)")
        void createWithSchedules() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
            when(groupRepository.saveAndFlush(any(MedicationScheduleGroup.class))).thenAnswer(inv -> {
                MedicationScheduleGroup saved = inv.getArgument(0);
                ReflectionTestUtils.setField(saved, "medicationScheduleGroupId", 20L);
                return saved;
            });
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(anyCollection(), eq(1L))).thenReturn(List.of(schedule(101L, me), schedule(102L, me)));

            groupService.createGroup(1L, new MedicationScheduleGroupCreateRequest(
                    "영양제", null, MedicationGroupColor.GREEN, List.of(101L, 102L)));

            verify(linkRepository).deleteByScheduleIdsOutsideGroup(anyCollection(), eq(20L));
        }

        @Test
        @DisplayName("남의 약을 넣으려 하면 없는 약과 같게 404")
        void createWithOthersSchedule() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
            when(groupRepository.saveAndFlush(any(MedicationScheduleGroup.class))).thenAnswer(inv -> inv.getArgument(0));
            // 남의 약은 회원 범위 조회에서 빠진다
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(anyCollection(), eq(1L)))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> groupService.createGroup(1L, new MedicationScheduleGroupCreateRequest(
                    "영양제", null, MedicationGroupColor.GREEN, List.of(201L))))
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("그룹 수정·삭제")
    class UpdateAndDelete {

        @Test
        @DisplayName("이름을 이미 있는 이름으로 바꾸면 409 DUPLICATE_GROUP_NAME (예전엔 DUPLICATE_MEMBER)")
        void renameToDuplicate() {
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(10L, 1L))
                    .thenReturn(Optional.of(group(10L, me, "영양제", MedicationGroupColor.GREEN)));
            when(groupRepository.existsByMember_MemberIdAndNameAndMedicationScheduleGroupIdNot(1L, "정신과 약", 10L))
                    .thenReturn(true);

            assertThatThrownBy(() -> groupService.updateGroup(1L, 10L,
                    new MedicationScheduleGroupUpdateRequest("정신과 약", null, null)))
                    .extracting("errorCode").isEqualTo(ErrorCode.DUPLICATE_GROUP_NAME);
        }

        @Test
        @DisplayName("null 필드는 그대로, 색만 바꾼다")
        void updateColorOnly() {
            MedicationScheduleGroup group = group(10L, me, "영양제", MedicationGroupColor.GREEN);
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(10L, 1L)).thenReturn(Optional.of(group));

            MedicationScheduleGroupResponse result = groupService.updateGroup(1L, 10L,
                    new MedicationScheduleGroupUpdateRequest(null, null, MedicationGroupColor.PINK));

            assertThat(result.name()).isEqualTo("영양제");
            assertThat(result.color()).isEqualTo(MedicationGroupColor.PINK);
            verify(linkRepository, never()).deleteByScheduleIdsOutsideGroup(anyCollection(), anyLong());
        }

        @Test
        @DisplayName("scheduleIds 로 구성을 바꾸면 빠진 약은 그룹에서 빠진다")
        void replaceSchedules() {
            MedicationScheduleGroup group = group(10L, me, "영양제", MedicationGroupColor.GREEN);
            group.addSchedule(schedule(101L, me));
            group.addSchedule(schedule(102L, me));
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(10L, 1L)).thenReturn(Optional.of(group));
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(anyCollection(), eq(1L))).thenReturn(List.of(schedule(102L, me), schedule(103L, me)));

            groupService.updateGroup(1L, 10L, new MedicationScheduleGroupUpdateRequest(null, null, null, List.of(102L, 103L)));

            assertThat(group.containsSchedule(101L)).isFalse();
            assertThat(group.containsSchedule(102L)).isTrue();
            assertThat(group.containsSchedule(103L)).isTrue();
        }

        @Test
        @DisplayName("삭제는 내 그룹만")
        void deleteOwnGroupOnly() {
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(10L, 2L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> groupService.deleteGroup(2L, 10L))
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_GROUP_NOT_FOUND);
            verify(groupRepository, never()).delete(any());
        }
    }

    @Nested
    @DisplayName("약 하나의 그룹 지정 (PUT /medication-schedule/{id}/group)")
    class Assign {

        @Test
        @DisplayName("내 약을 내 그룹에 넣으면 이전 그룹 연결을 지우고 새로 연결한다")
        void assign() {
            MedicationScheduleGroup group = group(10L, me, "영양제", MedicationGroupColor.GREEN);
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(java.util.Set.of(101L), 1L)).thenReturn(List.of(schedule(101L, me)));
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(10L, 1L)).thenReturn(Optional.of(group));

            MedicationScheduleResponse result = groupService.assignGroup(1L, 101L, 10L);

            verify(linkRepository).deleteByScheduleId(101L);
            assertThat(group.containsSchedule(101L)).isTrue();
            assertThat(result.groupId()).isEqualTo(10L);
            assertThat(result.groupName()).isEqualTo("영양제");
            assertThat(result.groupColor()).isEqualTo(MedicationGroupColor.GREEN);
        }

        @Test
        @DisplayName("groupId=null 이면 그룹에서 뺀다")
        void unassign() {
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(java.util.Set.of(101L), 1L)).thenReturn(List.of(schedule(101L, me)));

            MedicationScheduleResponse result = groupService.assignGroup(1L, 101L, null);

            verify(linkRepository).deleteByScheduleId(101L);
            assertThat(result.groupId()).isNull();
        }

        @Test
        @DisplayName("남의 약도 없는 약도 404")
        void othersSchedule() {
            // 남의 약도 없는 약도 회원 범위 조회에서 빠진다
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(java.util.Set.of(201L), 1L))
                    .thenReturn(List.of());
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(java.util.Set.of(999L), 1L))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> groupService.assignGroup(1L, 201L, 10L))
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
            assertThatThrownBy(() -> groupService.assignGroup(1L, 999L, 10L))
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_SCHEDULE_NOT_FOUND);
            verify(linkRepository, never()).deleteByScheduleId(anyLong());
        }

        @Test
        @DisplayName("내 약이라도 남의 그룹에는 못 넣는다 (404, 기존 연결도 그대로)")
        void othersGroup() {
            when(scheduleRepository.findAllByMedicationScheduleIdInAndMember_MemberId(java.util.Set.of(101L), 1L)).thenReturn(List.of(schedule(101L, me)));
            when(groupRepository.findByMedicationScheduleGroupIdAndMember_MemberId(30L, 1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> groupService.assignGroup(1L, 101L, 30L))
                    .extracting("errorCode").isEqualTo(ErrorCode.MEDICATION_GROUP_NOT_FOUND);
            verify(linkRepository, never()).deleteByScheduleId(anyLong());
        }

        @Test
        @DisplayName("스케줄 목록의 그룹 정보는 쿼리 한 번")
        void findGroupsBySchedules() {
            when(linkRepository.findGroupsByScheduleIds(List.of(101L, 102L))).thenReturn(List.of(
                    new ScheduleGroupProjection(101L, 10L, "영양제", MedicationGroupColor.GREEN)));

            Map<Long, ScheduleGroupProjection> result = groupService.findGroupsBySchedules(List.of(101L, 102L));

            assertThat(result).containsOnlyKeys(101L);
            assertThat(groupService.findGroupsBySchedules(List.of())).isEmpty();
            verify(linkRepository, times(1)).findGroupsByScheduleIds(any());
        }
    }
}
