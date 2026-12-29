package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.PackingDto;
import com.tripmate.service.PackingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/trips/{tripId}/packing")
public class PackingController {

    private final PackingService packingService;
    private final TripAccess tripAccess;

    public PackingController(PackingService packingService, TripAccess tripAccess) {
        this.packingService = packingService;
        this.tripAccess = tripAccess;
    }

    // GET: /api/trips/1/packing   내 짐. 처음이면 기본 목록이 들어간다
    @GetMapping
    public ResponseEntity<List<PackingDto.Item>> getItems(@PathVariable Long tripId) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.ok(packingService.items(tripId, me));
    }

    // POST: /api/trips/1/packing  { "label": "안대" }   이미 있거나 40개를 넘으면 409
    @PostMapping
    public ResponseEntity<List<PackingDto.Item>> add(@PathVariable Long tripId,
            @Valid @RequestBody PackingDto.AddRequest req) {
        var me = tripAccess.requireMember(tripId);
        return ResponseEntity.status(HttpStatus.CREATED).body(packingService.add(tripId, me, req));
    }

    // PUT: /api/trips/1/packing/3  { "packed": true }
    @PutMapping("/{itemId}")
    public ResponseEntity<Void> pack(@PathVariable Long tripId, @PathVariable Long itemId,
            @RequestBody PackingDto.PackRequest req) {
        packingService.pack(tripAccess.requireMember(tripId), itemId, req.packed());
        return ResponseEntity.noContent().build();
    }

    // DELETE: /api/trips/1/packing/3
    @DeleteMapping("/{itemId}")
    public ResponseEntity<Void> remove(@PathVariable Long tripId, @PathVariable Long itemId) {
        packingService.remove(tripAccess.requireMember(tripId), itemId);
        return ResponseEntity.noContent().build();
    }
}
