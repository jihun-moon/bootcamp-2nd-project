package com.tripmate.dto;

import java.util.List;
import java.util.Map;

public final class TravelDto {

    private TravelDto() {
    }

    // RoleService 가 DB 에서 꺼낸 값. 길찾기는 트랜잭션 밖에서 하려고 엔티티 대신 값만 담아 넘긴다
    // riders: 운전자 id -> 그 차에 탄 사람 id(운전자 빼고). 차 나누기(CarService)에서 온다. 비면 차마다 셈하지 않는다
    // 정한 숙소(stayTitle)까지 재고, 아직 안 정했으면(null) 방 지역(destination)까지 잰다
    public record Plan(String destination, String stayTitle, int memberCount, List<Car> cars,
            Map<Long, List<Long>> riders) {
    }

    // 차를 가져가는 사람, 또는 운전 칸에 들어간 사람. departure 는 서버 안에서만 쓰고 응답에 넣지 않는다
    public record Car(Long memberId, String name, String departure, boolean driving) {
    }

    // GET /api/trips/1/roles/travel
    // { "message": null, "goal": "숲속 독채 펜션",
    //   "legs": [ { "name": "재현", "driver": true, "km": 62, "minutes": 70, "toll": 3200, "fuel": 8800 } ],
    //   "perPerson": 6000, "perPassenger": 8000, "fuelPrice": 1700, "fuelSource": "어림값", "kmPerLiter": 12, "tips": [] }
    // perPassenger 는 운전한 사람을 빼고 나눈 값. 커뮤니티에서 가장 자주 싸우는 게 "운전자도 기름값 내나"라서 두 값을 나란히 준다
    public record Summary(String message, String goal, List<Leg> legs, Integer perPerson, Integer perPassenger,
            int fuelPrice, String fuelSource, int kmPerLiter, List<String> tips) {

        public static Summary unavailable(String message) {
            return new Summary(message, null, List.of(), null, null, 0, null, 0, List.of());
        }
    }

    // 편도 값. 길을 못 찾았으면 숫자 칸은 null 이고 note 에 까닭을 적는다.
    // 차를 나눴으면 그 차에 탄 사람(riderIds, 운전자 빼고)과 그 차 왕복을 탄 사람끼리 나눈 값(perRider: 운전자 포함, perPassenger: 운전자 빼고)
    public record Leg(Long memberId, String name, boolean driver,
            Integer km, Integer minutes, Integer toll, Integer fuel, String note,
            List<Long> riderIds, Integer perRider, Integer perPassenger) {

        public static Leg missing(Car car, String note) {
            return new Leg(car.memberId(), car.name(), car.driving(), null, null, null, null, note,
                    List.of(), null, null);
        }
    }
}
