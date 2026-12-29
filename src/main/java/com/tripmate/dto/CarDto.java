package com.tripmate.dto;

import com.tripmate.component.KakaoMapClient;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;
import java.util.List;

public final class CarDto {

    private CarDto() {
    }

    // GET /api/trips/1/cars
    // { "cars": [ { "driverId": 1, "driverName": "재현", "meetTime": "08:30", "meetPlace": "합정역 2번 출구",
    //               "riderIds": [3, 4] } ],
    //   "separateIds": [8], "stayTitle": "숲속 독채 펜션",
    //   "mart": { "name": "가평 하나로마트", "x": 127.51, "y": 37.83, "driverId": 2 } }
    // riderIds 는 운전자를 뺀 탄 사람, separateIds 는 따로 가는 사람, stayTitle 은 정한 숙소(아직이면 null),
    // mart 는 가는 길에 들를 마트(안 들르면 null)이고 driverId 는 들를 차
    public record Cars(List<Car> cars, List<Long> separateIds, String stayTitle, Mart mart) {
    }

    public record Mart(String name, double x, double y, Long driverId) {
    }

    // PUT /api/trips/1/cars/mart  { "name": "가평 하나로마트", "x": 127.51, "y": 37.83 }   좌표는 우리나라 안만
    public record MartRequest(@NotBlank @Size(max = 60) String name,
            @DecimalMin("124") @DecimalMax("132") double x, @DecimalMin("33") @DecimalMax("39") double y) {
    }

    public record Car(Long driverId, String driverName, LocalTime meetTime, String meetPlace, List<Long> riderIds) {
    }

    // 지도에 찍을 곳들의 이름. DB 에서 읽은 그대로이고 좌표는 TravelService 가 찾는다
    public record MapPlan(String region, String stayTitle, List<Stop> stops, Mart mart) {
    }

    // viaMart 는 여기서 떠나는 차가 마트에 들르는지
    public record Stop(String label, String place, boolean viaMart) {
    }

    // GET /api/trips/1/cars/map
    // { "goal": { "label": "숲속 독채 펜션", "x": 127.51, "y": 37.83 },
    //   "stops": [ { "label": "재현 차", "x": 126.91, "y": 37.54, "way": { "km": 62, "minutes": 70,
    //                "roadNames": ["강변북로", "서울양양고속도로"], "path": [ { "x": 126.91, "y": 37.54 }, ... ] } } ] }
    // 못 찾은 곳은 빠진다. goal 과 way(길을 못 찾음)는 null 일 수 있다.
    // 마트에 들르는 차는 way 가 마트를 거친 길이고 martMinutes 는 들러서 더 걸리는 분(안 들르면 null)
    public record TripMap(Spot goal, List<Start> stops) {
    }

    public record Start(String label, double x, double y, Way way, Integer martMinutes) {
    }

    public record Way(int km, int minutes, List<String> roadNames, List<KakaoMapClient.Point> path) {
    }

    public record Spot(String label, double x, double y) {
    }

    // 마트에 들를 차가 떠나는 곳(from). 출발 동네일 수 있어 서버 안에서만 쓴다
    public record MartSource(String region, String stayTitle, String from) {
    }

    // GET /api/trips/1/cars/marts
    // { "goal": "숲속 독채", "marts": [ { "name": "하나로마트", "meters": 820, "moreMinutes": 4, ... } ] }
    // meters 는 숙소에서 잰 거리(길가에서 찾은 곳은 null), moreMinutes 는 들르면 더 걸리는 시간(떠나는 곳을 모르면 null)
    public record Marts(String goal, List<MartOnWay> marts) {
    }

    public record MartOnWay(String name, String address, String url, double x, double y, Integer meters,
            Integer moreMinutes) {

        public static MartOnWay of(KakaoMapClient.Place place, Integer meters, Integer moreMinutes) {
            return new MartOnWay(place.name(), place.address(), place.pageUrl(), place.x(), place.y(), meters,
                    moreMinutes);
        }
    }

    // PUT /api/trips/1/cars/rides/3  { "driverId": 1 }   null 이면 따로 가요
    public record RideRequest(Long driverId) {
    }

    // PUT /api/trips/1/cars/1/meet  { "time": "08:30", "place": "수원역 4번 출구" }
    public record MeetRequest(LocalTime time, @Size(max = 40) String place) {
    }
}
