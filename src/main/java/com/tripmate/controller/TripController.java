package com.tripmate.controller;

import com.tripmate.component.CurrentUser;
import com.tripmate.component.TripAccess;
import com.tripmate.component.TripEvents;
import com.tripmate.dto.TripDto;
import com.tripmate.entity.VisitCount;
import com.tripmate.service.GuestService;
import com.tripmate.service.SettleService;
import com.tripmate.service.TripService;
import com.tripmate.service.VisitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
public class TripController {

    private final TripService tripService;
    private final TripEvents tripEvents;
    private final TripAccess tripAccess;
    private final CurrentUser currentUser;
    private final GuestService guestService;
    private final SettleService settleService;
    private final VisitService visitService;

    public TripController(TripService tripService, TripEvents tripEvents, TripAccess tripAccess,
                          CurrentUser currentUser, GuestService guestService, SettleService settleService,
                          VisitService visitService) {
        this.tripService = tripService;
        this.tripEvents = tripEvents;
        this.tripAccess = tripAccess;
        this.currentUser = currentUser;
        this.guestService = guestService;
        this.settleService = settleService;
        this.visitService = visitService;
    }

    // GET: /api/trips/1
    @GetMapping("/trips/{tripId}")
    public ResponseEntity<TripDto.Response> getTrip(@PathVariable Long tripId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(tripService.find(tripId, me));
    }

    // PUT: /api/trips/1/auto-talk  { "on": true }   때맞춰 카톡 보내기. 방장만
    @PutMapping("/trips/{tripId}/auto-talk")
    public ResponseEntity<TripDto.Response> updateAutoTalk(@PathVariable Long tripId,
                                                           @RequestBody TripDto.AutoTalk autoTalk) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updateAutoTalk(tripId, host, autoTalk.on()));
    }

    // PUT: /api/trips/1/solo  { "on": true }   혼자 가는 여행으로 쓰기. 방장만
    @PutMapping("/trips/{tripId}/solo")
    public ResponseEntity<TripDto.Response> updateSolo(@PathVariable Long tripId, @RequestBody TripDto.Solo solo) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updateSolo(tripId, host, solo.on()));
    }

    // PUT: /api/trips/1/duo  { "on": true }   둘이 가는 여행으로 쓰기. 방장만
    @PutMapping("/trips/{tripId}/duo")
    public ResponseEntity<TripDto.Response> updateDuo(@PathVariable Long tripId, @RequestBody TripDto.Duo duo) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updateDuo(tripId, host, duo.on()));
    }

    // PUT: /api/trips/1/rules  { "driverPaysFuel": false, "refundNoShow": false, "drinksSeparate": true }
    // 방장만. 참여자는 403
    @PutMapping("/trips/{tripId}/rules")
    public ResponseEntity<TripDto.Response> updateRules(@PathVariable Long tripId, @RequestBody TripDto.Rules rules) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updateRules(tripId, host, rules));
    }

    // POST: /api/trips/1/next   같은 멤버로 다음 여행(참여자 누구나). 만들면 201, 이미 있던 방이면 200
    // 두 사람이 같은 순간에 눌러 다음 방이 두 번 생기려 하면 unique 가 막아 409(GlobalExceptionHandler). 다시 누르면 먼저 생긴 방으로 간다
    @PostMapping("/trips/{tripId}/next")
    public ResponseEntity<TripDto.Next> next(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        var next = tripService.openNextTrip(tripId, currentUser.get());
        return ResponseEntity.status(next.created() ? HttpStatus.CREATED : HttpStatus.OK).body(next);
    }

    // POST: /api/trips/1/members  { "name": "할머니" }   이름만 넣기(방장). -> 201 방
    @PostMapping("/trips/{tripId}/members")
    public ResponseEntity<TripDto.Response> addNameOnly(@PathVariable Long tripId,
                                                        @RequestBody TripDto.NameOnlyRequest req) {
        var me = tripAccess.requireHost(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(tripService.addNameOnly(tripId, me, req.name()));
    }

    // POST: /api/trips/1/invite-code   초대 링크 새로 만들기(방장). -> 200 { "inviteCode": "..." }. 옛 링크는 404
    @PostMapping("/trips/{tripId}/invite-code")
    public ResponseEntity<TripDto.Invite> renewInviteCode(@PathVariable Long tripId) {
        tripAccess.requireHost(tripId);
        return ResponseEntity.ok(new TripDto.Invite(tripService.renewInviteCode(tripId)));
    }

    // DELETE: /api/trips/1/members/7   본인이면 나가기, 방장이면 남을 빼기(옛 초대 링크로 다시 못 옴). 그 밖은 403. -> 204
    @DeleteMapping("/trips/{tripId}/members/{memberId}")
    public ResponseEntity<Void> leave(@PathVariable Long tripId, @PathVariable Long memberId) {
        var me = tripAccess.requireSelfOrHost(tripId, memberId);
        var byHost = !me.getId().equals(memberId);
        settleService.requireNothingToSend(tripId, memberId, byHost);
        tripService.leave(tripId, memberId, byHost);
        return ResponseEntity.noContent().build();
    }

    // PUT: /api/trips/1/members/2/drinks  { "drinks": false }   본인이나 방장(못 오는 사람 대신 끄기)
    @PutMapping("/trips/{tripId}/members/{memberId}/drinks")
    public ResponseEntity<TripDto.Response> drinks(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody TripDto.DrinksRequest req) {
        var me = tripAccess.requireSelfOrHost(tripId, memberId);
        return ResponseEntity.ok(tripService.updateDrinks(tripId, me, memberId, req.drinks()));
    }

    // PUT: /api/trips/1/members/2/days  { "arriveOn": "2026-12-20", "leaveOn": null }   본인이나 방장. 늦게 오는·일찍 가는 날
    @PutMapping("/trips/{tripId}/members/{memberId}/days")
    public ResponseEntity<TripDto.Response> days(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody TripDto.DaysRequest req) {
        var me = tripAccess.requireSelfOrHost(tripId, memberId);
        return ResponseEntity.ok(tripService.updateDays(tripId, me, memberId, req));
    }

    // POST: /api/trips/1/members/9/merge  { "intoId": 2 }   방장만. 다른 브라우저로 다시 온 9번을 원래 2번 자리로.
    // 원래 자리가 손님이 아니거나 같은 자리·방장이면 409
    @PostMapping("/trips/{tripId}/members/{memberId}/merge")
    public ResponseEntity<TripDto.Response> merge(@PathVariable Long tripId, @PathVariable Long memberId,
            @Valid @RequestBody TripDto.MergeRequest req) {
        var me = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.mergeMember(tripId, me, memberId, req.intoId()));
    }

    // PUT: /api/trips/1  { "title": "강릉 우정 여행", "destination": "강릉" }   방장만
    @PutMapping("/trips/{tripId}")
    public ResponseEntity<TripDto.Response> rename(@PathVariable Long tripId,
            @Valid @RequestBody TripDto.RenameRequest req) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.rename(tripId, host, req));
    }

    // DELETE: /api/trips/1   방장만. 설문·역할·숙소·장보기·정산까지 모두 지워지고 되돌릴 수 없다 -> 204
    // 다녀와서 방장이 보낼 돈이 남아 있으면 409
    @DeleteMapping("/trips/{tripId}")
    public ResponseEntity<Void> delete(@PathVariable Long tripId) {
        var host = tripAccess.requireHost(tripId);
        settleService.requireNothingToSend(tripId, host.getId(), false);
        tripService.delete(tripId);
        return ResponseEntity.noContent().build();
    }

    // PUT: /api/trips/1/host  { "memberId": 3 }   방장만
    @PutMapping("/trips/{tripId}/host")
    public ResponseEntity<TripDto.Response> handOver(@PathVariable Long tripId,
            @Valid @RequestBody TripDto.HostRequest req) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.handOver(tripId, host, req.memberId()));
    }

    // POST: /api/trips/1/room-draw  { "rooms": 2 }   방 사람 누구나(몇 번째로 누가 뽑았는지 남는다)
    @PostMapping("/trips/{tripId}/room-draw")
    public ResponseEntity<TripDto.Response> drawRooms(@PathVariable Long tripId,
            @Valid @RequestBody TripDto.DrawRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(tripService.drawRooms(tripId, me, req.rooms()));
    }

    // POST: /api/trips/1/duty-draw  { "duty": "설거지" }   방 사람 누구나
    @PostMapping("/trips/{tripId}/duty-draw")
    public ResponseEntity<TripDto.Response> drawDuty(@PathVariable Long tripId,
            @Valid @RequestBody TripDto.DutyRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(tripService.drawDuty(tripId, me, req.duty()));
    }

    // PUT: /api/trips/1/meet  { "time": "08:00", "place": "합정역 2번 출구" }   방장만
    @PutMapping("/trips/{tripId}/meet")
    public ResponseEntity<TripDto.Response> meet(@PathVariable Long tripId, @Valid @RequestBody TripDto.Meet meet) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updateMeet(tripId, host, meet));
    }

    // GET: /api/trips/1/dates   날짜 맞추기 판(참여자 누구나)
    @GetMapping("/trips/{tripId}/dates")
    public ResponseEntity<TripDto.DatesBoard> dates(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(tripService.dates(tripId));
    }

    // PUT: /api/trips/1/members/2/dates  { "dates": ["2027-01-15", "2027-01-16"] }   본인 것만
    @PutMapping("/trips/{tripId}/members/{memberId}/dates")
    public ResponseEntity<TripDto.DatesBoard> saveDates(@PathVariable Long tripId, @PathVariable Long memberId,
            @Valid @RequestBody TripDto.DatesRequest req) {
        tripAccess.requireSelf(tripId, memberId);
        return ResponseEntity.ok(tripService.saveDates(tripId, memberId, req));
    }

    // PUT: /api/trips/1/period  { "startDate": "2027-01-15", "endDate": "2027-01-17" }   방장만
    @PutMapping("/trips/{tripId}/period")
    public ResponseEntity<TripDto.Response> setPeriod(@PathVariable Long tripId,
            @Valid @RequestBody TripDto.PeriodRequest req) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(tripService.updatePeriod(tripId, host, req));
    }

    // GET: /api/me/trips   첫 화면의 "내 여행방". 로그인 안 했으면 401(첫 화면은 로그인했을 때만 부른다)
    @GetMapping("/me/trips")
    public ResponseEntity<List<TripDto.Summary>> myTrips() {
        return ResponseEntity.ok(tripService.myTrips(currentUser.get()));
    }

    // POST: /api/trips  { "title": "겨울 펜션 2박 3일", "destination": "가평", "startDate": "2027-01-15", ... }
    @PostMapping("/trips")
    public ResponseEntity<TripDto.Response> createTrip(@Valid @RequestBody TripDto.CreateRequest req) {
        var trip = tripService.create(currentUser.get(), req);
        visitService.add(VisitCount.Place.TRIP, LocalDate.now(VisitService.KOREA));
        return ResponseEntity.status(HttpStatus.CREATED).body(trip);
    }

    // POST: /api/invites/3f9a1c2b7d4e/guest  { "name": "민재" }   로그인 없이 이름만.
    // 손님 계정을 만들어 이 브라우저를 로그인시키고(기억 쿠키 포함) 방에 넣는다
    @PostMapping("/invites/{inviteCode}/guest")
    public ResponseEntity<TripDto.Joined> joinAsGuest(@PathVariable String inviteCode,
            @Valid @RequestBody TripDto.GuestRequest req, HttpServletRequest request, HttpServletResponse response) {
        guestService.countAttempt(request);
        var hostUserId = tripService.checkGuestRoom(inviteCode);
        var user = guestService.signIn(req.name(), hostUserId, request, response);
        return ResponseEntity.ok(tripService.join(user, inviteCode));
    }

    // POST: /api/invites/3f9a1c2b7d4e
    @PostMapping("/invites/{inviteCode}")
    public ResponseEntity<TripDto.Joined> join(@PathVariable String inviteCode) {
        return ResponseEntity.ok(tripService.join(currentUser.get(), inviteCode));
    }

    // GET: /api/trips/1/events   (화면: new EventSource("/api/trips/1/events"))
    // 받는 것: event: change, data: members | roles | stays ... (값은 TripChanged 의 상수)
    @GetMapping(path = "/trips/{tripId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(@PathVariable Long tripId) throws IOException {
        var me = tripAccess.requireMember(tripId);
        // 배포 때 앞에 둔 중간 서버(nginx 등)가 gzip 으로 묶거나 모아 두면 알림이 바로 안 간다. no-transform 이면 압축을 건너뛴다
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
                .header("X-Accel-Buffering", "no")
                .body(tripEvents.subscribe(tripId, me.getId()));
    }
}
