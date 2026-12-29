package com.tripmate.controller;

import com.tripmate.entity.VisitCount;
import com.tripmate.service.VisitService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController
public class VisitController {

    private final VisitService visitService;

    public VisitController(VisitService visitService) {
        this.visitService = visitService;
    }

    public record VisitRequest(@NotNull VisitCount.Place place) {}

    // POST: /api/visits  { "place": "HOME" }   로그인 전에도 부른다. -> 204
    // 만든 방(TRIP)은 서버가 직접 센다. 화면이 보내면 400.
    // 알고 둔 한계: 누구나 부를 수 있어 일부러 여러 번 부르면 숫자가 커진다. 줄은 하루에 다섯을 넘지 않는다
    @PostMapping("/api/visits")
    public ResponseEntity<Void> add(@Valid @RequestBody VisitRequest req) {
        if (req.place() == VisitCount.Place.TRIP) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        visitService.add(req.place(), LocalDate.now(VisitService.KOREA));
        return ResponseEntity.noContent().build();
    }
}
