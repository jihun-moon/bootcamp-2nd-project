package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.SurveyDto;
import com.tripmate.service.SurveyService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/members/{memberId}/survey")
public class SurveyController {

    private final TripAccess tripAccess;
    private final SurveyService surveyService;

    public SurveyController(TripAccess tripAccess, SurveyService surveyService) {
        this.tripAccess = tripAccess;
        this.surveyService = surveyService;
    }

    // PUT: /api/trips/1/members/2/survey  { "activity": "INDOOR", "planning": "PLANNER", "hasCar": true, ... }
    // 다시 하면 고쳐 쓰니 POST 대신 PUT. 처음이든 다시든 같은 요청이다. 남의 설문은 대신 쓸 수 없다
    @PutMapping
    public ResponseEntity<SurveyDto.Response> saveSurvey(@PathVariable Long tripId, @PathVariable Long memberId,
                                                         @Valid @RequestBody SurveyDto.Request req) {
        tripAccess.self(tripId, memberId);
        return ResponseEntity.ok(surveyService.save(tripId, memberId, req));
    }

    // GET: /api/trips/1/members/2/survey
    // 이동 제약·출발 동네를 본인과 방장에게만 보이려고 보는 사람을 같이 넘긴다
    @GetMapping
    public ResponseEntity<SurveyDto.Response> getSurvey(@PathVariable Long tripId, @PathVariable Long memberId) {
        var viewer = tripAccess.me(tripId);
        return ResponseEntity.ok(surveyService.find(tripId, memberId, viewer));
    }
}
