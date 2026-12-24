package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.SurveyDto;
import com.tripmate.service.SurveyService;
import com.tripmate.service.SurveyTypeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/members/{memberId}/survey")
public class SurveyController {

    private final TripAccess tripAccess;
    private final SurveyService surveyService;
    private final SurveyTypeService surveyTypeService;

    public SurveyController(TripAccess tripAccess, SurveyService surveyService,
                            SurveyTypeService surveyTypeService) {
        this.tripAccess = tripAccess;
        this.surveyService = surveyService;
        this.surveyTypeService = surveyTypeService;
    }

    // PUT: /api/trips/1/members/2/survey  { "activity": "INDOOR", "planning": "PLANNER", "hasCar": true, ... }
    // 다시 하면 고쳐 쓰니 POST 대신 PUT. 처음이든 다시든 같은 요청이다. 남의 설문은 대신 쓸 수 없다
    @PutMapping
    public ResponseEntity<SurveyDto.Response> saveSurvey(@PathVariable Long tripId, @PathVariable Long memberId,
            @Valid @RequestBody SurveyDto.Request req) {
        tripAccess.requireSelf(tripId, memberId);
        return ResponseEntity.ok(surveyService.save(tripId, memberId, req));
    }

    // GET: /api/trips/1/members/2/survey
    // 이동 제약·출발 동네를 본인과 방장에게만 보이려고 보는 사람을 같이 넘긴다
    @GetMapping
    public ResponseEntity<SurveyDto.Response> getSurvey(@PathVariable Long tripId, @PathVariable Long memberId) {
        var viewer = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(surveyService.find(tripId, viewer, memberId));
    }

    // GET: /api/trips/9/members/70/survey/last   지난 방(2탄이면 1탄)에서 낸 내 답. 없으면 204
    @GetMapping("/last")
    public ResponseEntity<SurveyDto.Response> getLastSurvey(@PathVariable Long tripId, @PathVariable Long memberId) {
        var me = tripAccess.requireSelf(tripId, memberId);
        return surveyService.findLast(tripId, me).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    // POST: /api/trips/1/members/2/survey/type          나의 여행 유형. 처음이면 AI 가 지어 저장하고, 다음부터는 저장한 것
    // POST: /api/trips/1/members/2/survey/type?again=true "다른 이름으로 다시 짓기". 새로 지어 저장한다(그래서 GET 이 아니다)
    @PostMapping("/type")
    public ResponseEntity<SurveyDto.TravelType> travelType(@PathVariable Long tripId, @PathVariable Long memberId,
                                                           @RequestParam(defaultValue = "false") boolean again) {
        var me = tripAccess.requireSelf(tripId, memberId);
        return ResponseEntity.ok(surveyTypeService.type(tripId, me, again));
    }
}
