package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.StayDto;
import com.tripmate.service.StaySearchService;
import com.tripmate.service.StayService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/trips/{tripId}")
public class StayController {

    private final TripAccess tripAccess;
    private final StayService stayService;
    private final StaySearchService staySearchService;

    public StayController(TripAccess tripAccess, StayService stayService, StaySearchService staySearchService) {
        this.tripAccess = tripAccess;
        this.stayService = stayService;
        this.staySearchService = staySearchService;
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

    // POST: /api/trips/1/stays/search  { "wish": "바베큐 되는 조용한 독채" }
    @PostMapping("/stays/search")
    public ResponseEntity<StayDto.SearchResult> search(@PathVariable Long tripId,
            @Valid @RequestBody StayDto.SearchRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(staySearchService.search(tripId, me, req.wish()));
    }

    // POST: /api/trips/1/stays/recommend  { "type": null, "seen": [] }   설문이나 고른 종류에 맞는 세 곳
    @PostMapping("/stays/recommend")
    public ResponseEntity<StayDto.Recommendation> recommend(@PathVariable Long tripId,
            @Valid @RequestBody StayDto.RecommendRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(staySearchService.recommend(tripId, req));
    }

    // GET: /api/trips/1/stays/map   후보들의 지도 자리와 우리 차로 걸리는 시간
    @GetMapping("/stays/map")
    public ResponseEntity<List<StayDto.MapSpot>> map(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(staySearchService.map(tripId));
    }

    // GET: /api/trips/1/stays/nearby?kind=MART   정한 숙소 둘레의 마트·주유소·음식점
    @GetMapping("/stays/nearby")
    public ResponseEntity<StayDto.Nearby> nearby(@PathVariable Long tripId, @RequestParam StayDto.NearbyKind kind) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(staySearchService.nearby(tripId, kind));
    }

    // PATCH: /api/trips/1/stays/3  { "amenities": ["DETACHED"] } 또는
    // { "fee": { "price": 240000, "basePeople": 4, "extraPrice": 20000 } }
    @PatchMapping("/stays/{stayId}")
    public ResponseEntity<StayDto.StayView> updateStay(@PathVariable Long tripId, @PathVariable Long stayId,
            @Valid @RequestBody StayDto.UpdateRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(stayService.update(tripId, me, stayId, req));
    }

    // PUT: /api/trips/1/stays/3/memo  { "memo": "체크인 3시, 문 비밀번호는 전날 문자로" }   방 사람 누구나
    @PutMapping("/stays/{stayId}/memo")
    public ResponseEntity<Void> writeMemo(@PathVariable Long tripId, @PathVariable Long stayId,
            @Valid @RequestBody StayDto.MemoRequest req) {
        tripAccess.requireMember(tripId);
        stayService.writeMemo(tripId, stayId, req);
        return ResponseEntity.noContent().build();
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
