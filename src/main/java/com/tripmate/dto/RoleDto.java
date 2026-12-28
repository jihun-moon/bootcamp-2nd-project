package com.tripmate.dto;

import com.tripmate.entity.Assignment;
import com.tripmate.entity.Role;
import com.tripmate.entity.RoleKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class RoleDto {

    private RoleDto() {
    }

    // { "roleId": 4, "version": 0 }   roleId null = 미배정으로, version null = 지금 미배정인 사람
    public record MoveRequest(Long roleId, Long version) {
    }

    // { "title": "설거지", "required": false, "capacity": 2, "tasks": ["저녁 설거지", "분리수거"] }
    // 정원 8명·할 일 5개까지. 추천은 정원만큼 칸을 펼쳐 푸니 칸 수가 계산 시간을 정한다
    public record SaveRequest(@NotBlank @Size(max = 30) String title, boolean required,
            @Min(1) @Max(8) int capacity,
            @NotNull @Size(max = 5) List<@NotBlank @Size(max = 20) String> tasks) {
    }

    // roles.js 가 roles 와 assignments 를 따로 받아 칸을 그린다. 미배정은 참여자 목록에서 뺀 나머지
    public record Board(List<RoleView> roles, List<AssignmentView> assignments) {

        // noCar: 다 답했는데 차 있는 사람이 없다. 그러면 운전은 "꼭 한 명"이 아니다(당일치기 대중교통 모임)
        public static Board of(List<Role> roles, List<Assignment> assignments, boolean noCar) {
            return new Board(roles.stream().map(role -> RoleView.from(role, noCar)).toList(),
                    assignments.stream().map(AssignmentView::from).toList());
        }
    }

    // hostOnly 는 방장만 넣고 빼는 역할(총무). 화면이 누르기 전에 알려 준다
    public record RoleView(Long id, String title, boolean required, int capacity, List<String> tasks,
            boolean hostOnly) {

        static RoleView from(Role role, boolean noCar) {
            var required = role.isRequired() && !(noCar && role.getKind() == RoleKind.DRIVER);
            return new RoleView(role.getId(), role.getTitle(), required, role.getCapacity(),
                    List.copyOf(role.getTasks()), role.getKind() == RoleKind.TREASURER);
        }
    }

    public record AssignmentView(Long roleId, Long memberId, List<String> reasons, Long version) {

        static AssignmentView from(Assignment assignment) {
            return new AssignmentView(assignment.getRole().getId(), assignment.getMember().getId(),
                    List.copyOf(assignment.getReasons()), assignment.getVersion());
        }
    }
}
