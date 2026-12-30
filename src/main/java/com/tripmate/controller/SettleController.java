package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.SettleDto;
import com.tripmate.service.SettlePhotoService;
import com.tripmate.service.SettleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}")
public class SettleController {

    private final SettleService settleService;
    private final SettlePhotoService photoService;
    private final TripAccess tripAccess;

    public SettleController(SettleService settleService, SettlePhotoService photoService, TripAccess tripAccess) {
        this.settleService = settleService;
        this.photoService = photoService;
        this.tripAccess = tripAccess;
    }

    // GET: /api/trips/1/settlement   방 사람 누구나
    @GetMapping("/settlement")
    public ResponseEntity<SettleDto.Board> getBoard(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.board(tripId));
    }

    // PUT: /api/trips/1/settlement/link   방 사람 누구나. 정산 받는 링크 코드(없으면 만들고, 있으면 그대로)
    // 정산 글을 보낼 때 끝에 /s/{code} 를 붙인다. 카톡 안 브라우저처럼 로그인이 안 이어진 곳에서도 금액을 본다.
    // 둘이 동시에 처음 만들면 방마다 하나(unique)에 걸려 늦은 쪽은 409(GlobalExceptionHandler), 화면이 한 번 더 부른다
    @PutMapping("/settlement/link")
    public ResponseEntity<SettleDto.Link> link(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(new SettleDto.Link(settleService.linkCode(tripId)));
    }

    // PUT: /api/trips/1/dues  { "amount": 100000, "collectorId": 3 }   방장이나 총무
    @PutMapping("/dues")
    public ResponseEntity<SettleDto.Board> setDues(@PathVariable Long tripId,
            @Valid @RequestBody SettleDto.DuesRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.setDues(tripId, me, req));
    }

    // DELETE: /api/trips/1/dues   안 걷기로 했을 때. 이미 낸 사람이 있으면 409
    @DeleteMapping("/dues")
    public ResponseEntity<SettleDto.Board> removeDues(@PathVariable Long tripId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.removeDues(tripId, me));
    }

    // PUT: /api/trips/1/dues/paid/2   회비 냈어요(본인·총무·방장). 몇 번 눌러도 한 번
    @PutMapping("/dues/paid/{memberId}")
    public ResponseEntity<SettleDto.Board> markDues(@PathVariable Long tripId, @PathVariable Long memberId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.markDues(tripId, me, memberId));
    }

    // DELETE: /api/trips/1/dues/paid/2   잘못 누른 것 되돌리기
    @DeleteMapping("/dues/paid/{memberId}")
    public ResponseEntity<SettleDto.Board> unmarkDues(@PathVariable Long tripId, @PathVariable Long memberId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.unmarkDues(tripId, me, memberId));
    }

    // POST: /api/trips/1/expenses  { "kind": "FUEL", "memo": "주유 + 톨비", "amount": 64000 }   낸 사람은 본인
    // 같은 돈이 이미 있으면 적지 않고 409 와 그 줄을 준다. 화면이 물어보고 "sameOk": true 로 다시 보낸다
    @PostMapping("/expenses")
    public ResponseEntity<?> addExpense(@PathVariable Long tripId,
            @Valid @RequestBody SettleDto.ExpenseRequest req) {
        var me = tripAccess.requireMember(tripId);
        var result = settleService.addExpense(tripId, me, req);
        if (result.same() != null) return ResponseEntity.status(HttpStatus.CONFLICT).body(result.same());
        return ResponseEntity.status(HttpStatus.CREATED).body(result.board());
    }

    // POST: /api/trips/1/expenses/photo  { "image": "/9j/4AAQ..." }   영수증 사진을 읽어 금액·종류·가게 이름만 돌려준다.
    // 적지는 않는다. 화면이 칸을 채우고 사람이 "적기"를 누른다. AI 키가 없으면 503
    @PostMapping("/expenses/photo")
    public ResponseEntity<SettleDto.PhotoRead> readPhoto(@PathVariable Long tripId,
            @Valid @RequestBody SettleDto.Photo photo) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(photoService.read(me, photo.image()));
    }

    // POST: /api/trips/1/payments  { "fromId": 2, "toId": 1, "amount": 20000 }   보냈어요/받았어요(보낸·받은 사람, 방장)
    @PostMapping("/payments")
    public ResponseEntity<SettleDto.Board> markPaid(@PathVariable Long tripId,
            @Valid @RequestBody SettleDto.PaymentRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(settleService.markPaid(tripId, me, req));
    }

    // POST: /api/trips/1/payments/all  { "sending": true, "total": 1673500 }   내가 보낼 줄 모두(false 면 받을 줄 모두)
    @PostMapping("/payments/all")
    public ResponseEntity<SettleDto.Board> markAllPaid(@PathVariable Long tripId,
            @Valid @RequestBody SettleDto.AllPaidRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(settleService.markAllPaid(tripId, me, req));
    }

    // DELETE: /api/trips/1/payments/4   잘못 누른 것 되돌리기
    @DeleteMapping("/payments/{paymentId}")
    public ResponseEntity<SettleDto.Board> unmarkPaid(@PathVariable Long tripId, @PathVariable Long paymentId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.unmarkPaid(tripId, me, paymentId));
    }

    // DELETE: /api/trips/1/expenses/3   낸 사람 본인이나 방장
    @DeleteMapping("/expenses/{expenseId}")
    public ResponseEntity<SettleDto.Board> removeExpense(@PathVariable Long tripId, @PathVariable Long expenseId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(settleService.removeExpense(tripId, me, expenseId));
    }
}
