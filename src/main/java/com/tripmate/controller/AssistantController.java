package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.AssistantDto;
import com.tripmate.service.AssistantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/assistant")
public class AssistantController {

    private final AssistantService assistantService;
    private final TripAccess tripAccess;

    public AssistantController(AssistantService assistantService, TripAccess tripAccess) {
        this.assistantService = assistantService;
        this.tripAccess = tripAccess;
    }

    // GET: /api/trips/1/assistant   방 비서가 켜져 있는지(AI 키가 있는지), 이번 한 시간에 몇 번 더 물을 수 있는지
    @GetMapping
    public ResponseEntity<AssistantDto.Status> status(@PathVariable Long tripId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(assistantService.status(me));
    }

    // POST: /api/trips/1/assistant  { "question": "아직 설문 안 한 사람 누구야?", "history": [] }   방 사람 누구나
    @PostMapping
    public ResponseEntity<AssistantDto.Reply> ask(@PathVariable Long tripId,
            @Valid @RequestBody AssistantDto.Question question) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(assistantService.ask(tripId, me, question));
    }
}
