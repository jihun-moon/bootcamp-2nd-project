package com.tripmate.dto;

import com.tripmate.component.KakaoMapClient;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;
import java.util.List;

public final class CarDto {

    private CarDto() {
    }

    // GET /api/trips/1/cars
    // { "cars": [ { "driverId": 1, "driverName": "재현", "meetTime": "08:30", "meetPlace": "합정역 2번 출구",
    //               "riderIds": [3, 4] } ],
    //   "separateIds": [8] }   riderIds 는 운전자를 뺀 탄 사람, separateIds 는 따로 가는 사람
    public record Cars(List<Car> cars, List<Long> separateIds) {
    }

    public record Car(Long driverId, String driverName, LocalTime meetTime, String meetPlace, List<Long> riderIds) {
    }

    // 지도에 찍을 곳들의 이름. DB 에서 읽은 그대로이고 좌표는 TravelService 가 찾는다
    public record MapPlan(String region, String stayTitle, List<Stop> stops) {
    }

    public record Stop(String label, String place) {
    }

    // GET /api/trips/1/cars/map
    // { "goal": { "label": "숲속 독채 펜션", "x": 127.51, "y": 37.83 },
    //   "stops": [ { "label": "재현 차", "x": 126.91, "y": 37.54, "way": { "km": 62, "minutes": 70,
    //                "roadNames": ["강변북로", "서울양양고속도로"], "path": [ { "x": 126.91, "y": 37.54 }, ... ] } } ] }
    // 못 찾은 곳은 빠진다. goal 과 way(길을 못 찾음)는 null 일 수 있다
    public record TripMap(Spot goal, List<Start> stops) {
    }

    public record Start(String label, double x, double y, Way way) {
    }

    public record Way(int km, int minutes, List<String> roadNames, List<KakaoMapClient.Point> path) {
    }

    public record Spot(String label, double x, double y) {
    }

    // PUT /api/trips/1/cars/rides/3  { "driverId": 1 }   null 이면 따로 가요
    public record RideRequest(Long driverId) {
    }

    // PUT /api/trips/1/cars/1/meet  { "time": "08:30", "place": "수원역 4번 출구" }
    public record MeetRequest(LocalTime time, @Size(max = 40) String place) {
    }
}
