package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.CarDto;
import com.tripmate.service.CarService;
import com.tripmate.service.RidePlanService;
import com.tripmate.service.TravelService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trips/{tripId}/cars")
public class CarController {

    private final TripAccess tripAccess;
    private final CarService carService;
    private final TravelService travelService;
    private final RidePlanService ridePlanService;

    public CarController(TripAccess tripAccess, CarService carService, TravelService travelService,
                         RidePlanService ridePlanService) {
        this.tripAccess = tripAccess;
        this.carService = carService;
        this.travelService = travelService;
        this.ridePlanService = ridePlanService;
    }

    // GET: /api/trips/1/cars
    @GetMapping
    public ResponseEntity<CarDto.Cars> cars(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(carService.cars(tripId));
    }

    // GET: /api/trips/1/cars/map
    // 카카오를 부르므로 차 상자가 화면에 보일 때, 곳이 바뀌었을 때만 부른다. 기다리는 동안 DB 연결을 잡지 않게 읽기를 먼저 끝낸다
    @GetMapping("/map")
    public ResponseEntity<CarDto.TripMap> map(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(travelService.map(carService.mapPlan(tripId)));
    }

    // PUT: /api/trips/1/cars/mart  { "name": "가평 하나로마트", "x": 127.51, "y": 37.83 }   가는 길에 들르기. 누구나
    @PutMapping("/mart")
    public ResponseEntity<CarDto.Cars> stopAtMart(@PathVariable Long tripId,
            @Valid @RequestBody CarDto.MartRequest req) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(carService.stopAtMart(tripId, req));
    }

    // DELETE: /api/trips/1/cars/mart   안 들르기
    @DeleteMapping("/mart")
    public ResponseEntity<CarDto.Cars> skipMart(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(carService.skipMart(tripId));
    }

    // PUT: /api/trips/1/cars/rides/3  { "driverId": 1 }   driverId 가 null 이면 따로 가요
    // 내 자리는 내가 고르고, 못 고르는 사람 자리는 방장이 옮겨 준다
    @PutMapping("/rides/{memberId}")
    public ResponseEntity<CarDto.Cars> ride(@PathVariable Long tripId, @PathVariable Long memberId,
            @RequestBody CarDto.RideRequest req) {
        tripAccess.requireSelfOrHost(tripId, memberId);
        return ResponseEntity.ok(carService.chooseCar(tripId, memberId, req.driverId()));
    }

    // GET: /api/trips/1/cars/rides/3/from  -> { "place": "서울 마포구" }   본인과 방장만
    @GetMapping("/rides/{memberId}/from")
    public ResponseEntity<CarDto.RideFrom> rideFrom(@PathVariable Long tripId, @PathVariable Long memberId) {
        tripAccess.requireSelfOrHost(tripId, memberId);
        return ResponseEntity.ok(carService.rideFrom(tripId, memberId));
    }

    // PUT: /api/trips/1/cars/rides/3/from  { "place": "서울 마포구" }   비우면 지운다
    @PutMapping("/rides/{memberId}/from")
    public ResponseEntity<CarDto.Cars> changeRideFrom(@PathVariable Long tripId, @PathVariable Long memberId,
            @Valid @RequestBody CarDto.RideFrom req) {
        tripAccess.requireSelfOrHost(tripId, memberId);
        return ResponseEntity.ok(carService.changeRideFrom(tripId, memberId, req.place()));
    }

    // GET: /api/trips/1/cars/1/plan   한곳에 모일지 태우러 갈지. 태우는 차례가 나와서 그 차 운전자와 방장만 본다
    @GetMapping("/{driverId}/plan")
    public ResponseEntity<CarDto.RidePlan> plan(@PathVariable Long tripId, @PathVariable Long driverId) {
        tripAccess.requireSelfOrHost(tripId, driverId);
        return ResponseEntity.ok(ridePlanService.plan(tripId, driverId));
    }

    // GET: /api/trips/1/cars/marts   가는 길에 들르기 좋은 마트. 덜 돌아가는 순
    @GetMapping("/marts")
    public ResponseEntity<CarDto.Marts> marts(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(ridePlanService.marts(tripId));
    }

    // PUT: /api/trips/1/cars/1/meet  { "time": "08:30", "place": "수원역 4번 출구" }
    // 태우는 곳은 그 차 운전자가 정하고, 운전자가 못 하면 방장이 정한다
    @PutMapping("/{driverId}/meet")
    public ResponseEntity<CarDto.Cars> meet(@PathVariable Long tripId, @PathVariable Long driverId,
            @Valid @RequestBody CarDto.MeetRequest req) {
        tripAccess.requireSelfOrHost(tripId, driverId);
        return ResponseEntity.ok(carService.updateMeet(tripId, driverId, req));
    }
}
