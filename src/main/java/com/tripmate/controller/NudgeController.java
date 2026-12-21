package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.NudgeDto;
import com.tripmate.service.NudgeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/trips/{tripId}/nudges")
public class NudgeController {

    private final NudgeService nudgeService;
    private final TripAccess tripAccess;

    public NudgeController(NudgeService nudgeService, TripAccess tripAccess) {
        this.nudgeService = nudgeService;
        this.tripAccess = tripAccess;
    }

    // POST: /api/trips/1/nudges  { "memberIds": [3, 4], "kind": "VOTE" }
    @PostMapping
    public ResponseEntity<NudgeDto.SendResult> send(@PathVariable Long tripId,
                                                    @Valid @RequestBody NudgeDto.SendRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(nudgeService.send(tripId, me, req, Instant.now()));
    }

    // GET: /api/trips/1/nudges   내가 받은 콕
    @GetMapping
    public ResponseEntity<List<NudgeDto.View>> mine(@PathVariable Long tripId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(nudgeService.mine(me, Instant.now()));
    }

    // DELETE: /api/trips/1/nudges/7
    @DeleteMapping("/{nudgeId}")
    public ResponseEntity<Void> dismiss(@PathVariable Long tripId, @PathVariable Long nudgeId) {
        var me = tripAccess.requireMember(tripId);
        nudgeService.dismiss(me, nudgeId);
        return ResponseEntity.noContent().build();
    }
}
