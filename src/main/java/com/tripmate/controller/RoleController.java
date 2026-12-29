package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.RoleDto;
import com.tripmate.dto.TravelDto;
import com.tripmate.service.RoleService;
import com.tripmate.service.TravelService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/roles")
public class RoleController {

    private final TripAccess tripAccess;
    private final RoleService roleService;
    private final TravelService travelService;

    public RoleController(TripAccess tripAccess, RoleService roleService, TravelService travelService) {
        this.tripAccess = tripAccess;
        this.roleService = roleService;
        this.travelService = travelService;
    }

    // GET: /api/trips/1/roles
    @GetMapping
    public ResponseEntity<RoleDto.Board> getBoard(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(roleService.board(tripId));
    }

    // PATCH: /api/trips/1/roles/assignments/2  { "roleId": 4, "version": 0 }
    // 보드는 같이 쓰는 것이라 방 참여자면 누구 카드든 옮길 수 있다(총무를 넣고 빼는 것만 방장). 그 사이 누가 먼저 옮겼으면 409
    // (version 이 다르면 RoleService 가, 저장하는 순간에 겹치면 GlobalExceptionHandler 가 준다)
    @PatchMapping("/assignments/{memberId}")
    public ResponseEntity<RoleDto.Board> move(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody RoleDto.MoveRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(roleService.move(tripId, me, memberId, req));
    }

    // POST: /api/trips/1/roles/assignments/2/swap  { "myVersion": 0, "version": 2 }
    // 나와 그 사람의 역할을 맞바꾼다. 총무 자리는 지금 총무나 방장만(403), 그 사이 누가 옮겼으면 409
    @PostMapping("/assignments/{memberId}/swap")
    public ResponseEntity<RoleDto.Board> swap(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody RoleDto.SwapRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(roleService.swap(tripId, me, memberId, req));
    }

    // POST: /api/trips/1/roles  { "title": "설거지", "required": false, "capacity": 2, "tasks": ["저녁 설거지"] }
    // 역할을 더하고 고치고 지우는 건 모두의 보드를 바꾸니 방장만 한다
    @PostMapping
    public ResponseEntity<RoleDto.Board> addRole(@PathVariable Long tripId,
            @Valid @RequestBody RoleDto.SaveRequest req) {
        tripAccess.requireHost(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(roleService.addRole(tripId, req));
    }

    // PATCH: /api/trips/1/roles/4  본문은 POST 와 같다(바뀌지 않은 칸도 다 보낸다)
    @PatchMapping("/{roleId}")
    public ResponseEntity<RoleDto.Board> updateRole(@PathVariable Long tripId, @PathVariable Long roleId,
            @Valid @RequestBody RoleDto.SaveRequest req) {
        tripAccess.requireHost(tripId);
        return ResponseEntity.ok(roleService.updateRole(tripId, roleId, req));
    }

    // DELETE: /api/trips/1/roles/4   그 역할에 있던 사람은 미배정으로
    @DeleteMapping("/{roleId}")
    public ResponseEntity<Void> deleteRole(@PathVariable Long tripId, @PathVariable Long roleId) {
        tripAccess.requireHost(tripId);
        roleService.deleteRole(tripId, roleId);
        return ResponseEntity.noContent().build();
    }

    // POST: /api/trips/1/roles/recommend   모두의 배정을 갈아엎으니 방장만 한다
    @PostMapping("/recommend")
    public ResponseEntity<RoleDto.Board> recommend(@PathVariable Long tripId) {
        tripAccess.requireHost(tripId);
        return ResponseEntity.ok(roleService.recommend(tripId));
    }

    // GET: /api/trips/1/roles/travel
    // 카카오 길찾기를 부르므로 보드를 읽을 때마다가 아니라 화면에서 "계산하기"를 누를 때만 부른다
    @GetMapping("/travel")
    public ResponseEntity<TravelDto.Summary> travel(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(travelService.estimate(roleService.travelPlan(tripId)));
    }
}
