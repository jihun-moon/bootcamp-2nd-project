package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.ShoppingDto;
import com.tripmate.entity.ShoppingItem;
import com.tripmate.service.ShoppingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/shopping")
public class ShoppingController {

    private final ShoppingService shoppingService;
    private final TripAccess tripAccess;

    public ShoppingController(ShoppingService shoppingService, TripAccess tripAccess) {
        this.shoppingService = shoppingService;
        this.tripAccess = tripAccess;
    }

    // GET: /api/trips/1/shopping   방 사람 누구나
    @GetMapping
    public ResponseEntity<ShoppingDto.Board> getBoard(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.board(tripId));
    }

    // PUT: /api/trips/1/shopping/plan  { "meatGrams": 300 }   바꿀 칸만. 방 사람 누구나
    @PutMapping("/plan")
    public ResponseEntity<ShoppingDto.Board> plan(@PathVariable Long tripId,
            @Valid @RequestBody ShoppingDto.PlanRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.savePlan(tripId, req));
    }

    // PUT: /api/trips/1/shopping/memo  { "memo": "숯은 펜션에 있대", "before": "" }   방 사람 누구나. 그사이 남이 고쳤으면 409
    @PutMapping("/memo")
    public ResponseEntity<ShoppingDto.Board> memo(@PathVariable Long tripId,
            @Valid @RequestBody ShoppingDto.MemoRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.saveMemo(tripId, req));
    }

    // POST: /api/trips/1/shopping/memo/lines  { "text": "마시멜로 2봉 (예린)" }   살 것 한 줄 보태기
    @PostMapping("/memo/lines")
    public ResponseEntity<ShoppingDto.Board> addMemoLine(@PathVariable Long tripId,
            @Valid @RequestBody ShoppingDto.MemoLineRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(shoppingService.addMemoLine(tripId, req.text()));
    }

    // PUT: /api/trips/1/shopping/memo/lines  { "text": "삼겹살 2kg", "checked": true }   담았어요. 그새 지워진 줄이면 404
    @PutMapping("/memo/lines")
    public ResponseEntity<ShoppingDto.Board> checkMemoLine(@PathVariable Long tripId,
            @Valid @RequestBody ShoppingDto.MemoCheckRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.checkMemoLine(tripId, req.text(), req.checked()));
    }

    // PUT: /api/trips/1/shopping/items/PORK_BELLY  { "amount": null }   "내가 살게"(산 뒤엔 amount 를 적어 다시)
    // 둘이 같은 줄을 거의 동시에 누르면 (trip, item) 유일 제약에 걸려 늦은 쪽은 409(GlobalExceptionHandler)
    @PutMapping("/items/{item}")
    public ResponseEntity<ShoppingDto.Board> claim(@PathVariable Long tripId, @PathVariable ShoppingItem item,
            @Valid @RequestBody ShoppingDto.ClaimRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.claim(tripId, me, item, req));
    }

    // DELETE: /api/trips/1/shopping/items/PORK_BELLY   맡은 사람이나 방장이 내려놓기
    @DeleteMapping("/items/{item}")
    public ResponseEntity<ShoppingDto.Board> release(@PathVariable Long tripId, @PathVariable ShoppingItem item) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.release(tripId, me, item));
    }

    // PUT: /api/trips/1/shopping/removed/SOJU   기본 목록에서 빼기. 방 사람 누구나. 누가 맡은 줄이면 409
    @PutMapping("/removed/{item}")
    public ResponseEntity<ShoppingDto.Board> removeItem(@PathVariable Long tripId, @PathVariable ShoppingItem item) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.removeItem(tripId, item));
    }

    // DELETE: /api/trips/1/shopping/removed/SOJU   뺀 것 다시 넣기. 방 사람 누구나
    @DeleteMapping("/removed/{item}")
    public ResponseEntity<ShoppingDto.Board> restoreItem(@PathVariable Long tripId, @PathVariable ShoppingItem item) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.restoreItem(tripId, item));
    }

    // PUT: /api/trips/1/shopping/checked/SPEAKER   담았어요·챙겼어요. 방 사람 누구나
    @PutMapping("/checked/{item}")
    public ResponseEntity<ShoppingDto.Board> checkItem(@PathVariable Long tripId, @PathVariable ShoppingItem item) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.checkItem(tripId, me, item, true));
    }

    // DELETE: /api/trips/1/shopping/checked/SPEAKER   표시 지우기
    @DeleteMapping("/checked/{item}")
    public ResponseEntity<ShoppingDto.Board> uncheckItem(@PathVariable Long tripId, @PathVariable ShoppingItem item) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.checkItem(tripId, me, item, false));
    }

    // PUT: /api/trips/1/shopping/extras/3/checked   직접 더한 줄도 같다
    @PutMapping("/extras/{extraId}/checked")
    public ResponseEntity<ShoppingDto.Board> checkExtra(@PathVariable Long tripId, @PathVariable Long extraId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.checkExtra(tripId, me, extraId, true));
    }

    // DELETE: /api/trips/1/shopping/extras/3/checked
    @DeleteMapping("/extras/{extraId}/checked")
    public ResponseEntity<ShoppingDto.Board> uncheckExtra(@PathVariable Long tripId, @PathVariable Long extraId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.checkExtra(tripId, me, extraId, false));
    }

    // POST: /api/trips/1/shopping/extras  { "label": "마시멜로", "quantity": "2봉", "bring": false }   방 사람 누구나
    // 정해진 목록에 없는 것을 더한다. 방마다 30줄까지(넘거나 이미 있는 이름이면 409)
    @PostMapping("/extras")
    public ResponseEntity<ShoppingDto.Board> addExtra(@PathVariable Long tripId,
            @Valid @RequestBody ShoppingDto.ExtraRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(shoppingService.addExtra(tripId, me, req));
    }

    // PUT: /api/trips/1/shopping/extras/3  { "amount": null }   직접 더한 줄 "내가 살게"(산 뒤엔 amount). 남이 맡았으면 409
    @PutMapping("/extras/{extraId}")
    public ResponseEntity<ShoppingDto.Board> claimExtra(@PathVariable Long tripId, @PathVariable Long extraId,
            @Valid @RequestBody ShoppingDto.ClaimRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.claimExtra(tripId, me, extraId, req));
    }

    // DELETE: /api/trips/1/shopping/extras/3/claim   맡은 사람이나 방장이 내려놓기
    @DeleteMapping("/extras/{extraId}/claim")
    public ResponseEntity<ShoppingDto.Board> releaseExtra(@PathVariable Long tripId, @PathVariable Long extraId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.releaseExtra(tripId, me, extraId));
    }

    // DELETE: /api/trips/1/shopping/extras/3   더한 사람이나 방장이 줄 빼기. 누가 맡은 줄이면 409
    @DeleteMapping("/extras/{extraId}")
    public ResponseEntity<ShoppingDto.Board> removeExtra(@PathVariable Long tripId, @PathVariable Long extraId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(shoppingService.removeExtra(tripId, me, extraId));
    }
}
