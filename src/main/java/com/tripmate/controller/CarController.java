package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.CarDto;
import com.tripmate.service.CarService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/cars")
public class CarController {

    private final TripAccess tripAccess;
    private final CarService carService;

    public CarController(TripAccess tripAccess, CarService carService) {
        this.tripAccess = tripAccess;
        this.carService = carService;
    }

    // GET: /api/trips/1/cars
    @GetMapping
    public ResponseEntity<CarDto.Cars> cars(@PathVariable Long tripId) {
        tripAccess.me(tripId);
        return ResponseEntity.ok(carService.cars(tripId));
    }

    // PUT: /api/trips/1/cars/rides/3  { "driverId": 1 }   driverId 가 null 이면 따로 가요
    // 내 자리는 내가 고르고, 못 고르는 사람 자리는 방장이 옮겨 준다
    @PutMapping("/rides/{memberId}")
    public ResponseEntity<CarDto.Cars> ride(@PathVariable Long tripId, @PathVariable Long memberId,
                                            @RequestBody CarDto.RideRequest req) {
        tripAccess.selfOrHost(tripId, memberId);
        return ResponseEntity.ok(carService.ride(tripId, memberId, req.driverId()));
    }

    // PUT: /api/trips/1/cars/1/meet  { "time": "08:30", "place": "수원역 4번 출구" }
    // 태우는 곳은 그 차 운전자가 정하고, 운전자가 못 하면 방장이 정한다
    @PutMapping("/{driverId}/meet")
    public ResponseEntity<CarDto.Cars> meet(@PathVariable Long tripId, @PathVariable Long driverId,
                                            @Valid @RequestBody CarDto.MeetRequest req) {
        tripAccess.selfOrHost(tripId, driverId);
        return ResponseEntity.ok(carService.meet(tripId, driverId, req));
    }
}
