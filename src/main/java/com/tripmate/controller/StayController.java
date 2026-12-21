package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.StayDto;
import com.tripmate.service.StayService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}")
public class StayController {

    private final TripAccess tripAccess;
    private final StayService stayService;

    public StayController(TripAccess tripAccess, StayService stayService) {
        this.tripAccess = tripAccess;
        this.stayService = stayService;
    }

    // GET: /api/trips/1/stays
    @GetMapping("/stays")
    public ResponseEntity<StayDto.Board> getBoard(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(stayService.board(tripId));
    }

    // POST: /api/trips/1/stays  { "url": "https://example.com/stay/1", "title": "숲속 독채", "price": 238000, ... }
    @PostMapping("/stays")
    public ResponseEntity<StayDto.StayView> addStay(@PathVariable Long tripId,
            @Valid @RequestBody StayDto.CreateRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(stayService.add(tripId, me, req));
    }

    // POST: /api/trips/1/stays/preview  { "url": "https://...", "title": "브룩5" }
    // url 에 공유 글을 통째로 넣어도 된다: "[카카오맵] 가평펜션 ... https://kko.to/x"
    @PostMapping("/stays/preview")
    public ResponseEntity<StayDto.Preview> preview(@PathVariable Long tripId,
            @Valid @RequestBody StayDto.PreviewRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(stayService.preview(tripId, me, req));
    }

    // PATCH: /api/trips/1/stays/3  { "amenities": ["DETACHED", "HEATED_POOL"] }
    @PatchMapping("/stays/{stayId}")
    public ResponseEntity<StayDto.StayView> updateStay(@PathVariable Long tripId, @PathVariable Long stayId,
            @RequestBody StayDto.UpdateRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(stayService.update(tripId, me, stayId, req));
    }

    // DELETE: /api/trips/1/stays/3
    @DeleteMapping("/stays/{stayId}")
    public ResponseEntity<Void> deleteStay(@PathVariable Long tripId, @PathVariable Long stayId) {
        var me = tripAccess.requireMember(tripId);
        stayService.delete(tripId, me, stayId);
        return ResponseEntity.noContent().build();
    }

    // PUT: /api/trips/1/stays/chosen  { "stayId": 3 }   방장만. null 이면 마감 풀기
    @PutMapping("/stays/chosen")
    public ResponseEntity<Void> chooseStay(@PathVariable Long tripId, @RequestBody StayDto.ChooseRequest req) {
        tripAccess.requireHost(tripId);
        stayService.choose(tripId, req);
        return ResponseEntity.noContent().build();
    }

    // PUT: /api/trips/1/votes/2  { "stayId": 3 }   본인 표만. 다시 보내면 표를 옮기고 null 이면 취소
    @PutMapping("/votes/{memberId}")
    public ResponseEntity<Void> vote(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody StayDto.VoteRequest req) {
        var me = tripAccess.requireSelf(tripId, memberId);
        stayService.vote(tripId, me, req);
        return ResponseEntity.noContent().build();
    }
}
