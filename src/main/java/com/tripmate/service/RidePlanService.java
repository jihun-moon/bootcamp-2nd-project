package com.tripmate.service;

import com.tripmate.component.KakaoMapClient;
import com.tripmate.dto.CarDto;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

// "한곳에 모여 갈까, 차가 태우러 돌까"와 "장은 어느 마트에서 볼까"를 걸리는 시간으로 고른다.
// 둘 다 셈으로 정해지는 일이라 AI 를 부르지 않는다. 시간은 카카오 길찾기에서 오고 출발 동네는 내보내지 않는다
@Service
public class RidePlanService {

    // 차 한 대에 태우는 사람. 도는 차례를 모두 견주면 넷이 24가지다
    private static final int MAX_RIDERS = 4;
    private static final int MAX_STATIONS = 3;
    private static final int STOP_MINUTES = 5;          // 한 사람 태울 때마다 서는 시간
    // shortcut: 대중교통 시간은 카카오가 주지 않아 차로 걸리는 시간의 1.5배로 어림한다. 대중교통 길찾기 API 를 쓰게 되면 바꾼다
    private static final double TRANSIT_TIMES = 1.5;
    private static final int WORTH_MOVING_MINUTES = 5;  // 이만큼은 덜 돌아야 다른 차를 권한다
    private static final int SEATS = 5;
    private static final double SAME_PLACE_DEGREES = 0.003;   // 300m 쯤. 카카오는 너무 가까우면 길을 못 준다
    private static final int MAX_MARTS = 5;
    private static final double[] NEAR_GOAL = {0.6, 0.85};    // 길의 이쯤에서도 마트를 찾는다. 출발지 쪽은 짐을 오래 싣는다

    private final CarService carService;
    private final TravelService travelService;
    private final StayService stayService;
    private final KakaoMapClient kakaoMapClient;
    private final AsyncTaskExecutor applicationTaskExecutor;

    public RidePlanService(CarService carService, TravelService travelService, StayService stayService,
                           KakaoMapClient kakaoMapClient, AsyncTaskExecutor applicationTaskExecutor) {
        this.carService = carService;
        this.travelService = travelService;
        this.stayService = stayService;
        this.kakaoMapClient = kakaoMapClient;
        this.applicationTaskExecutor = applicationTaskExecutor;
    }

    public CarDto.RidePlan plan(Long tripId, Long driverId) {
        var source = carService.rideSource(tripId, driverId);
        stayService.countLinkRead(tripId);
        var goal = goal(source.region(), source.stayTitle());

        var pointById = new LinkedHashMap<Long, KakaoMapClient.Point>();
        source.placeById().forEach((id, place) ->
                kakaoMapClient.find(place).ifPresent(point -> pointById.put(id, point)));
        var driver = pointById.get(driverId);
        var riders = source.riderIds().stream().filter(pointById::containsKey).limit(MAX_RIDERS).toList();
        var missing = new ArrayList<>(source.riderIds().stream().filter(id -> !pointById.containsKey(id)).toList());
        if (driver == null) missing.add(0, driverId);
        if (driver == null || riders.isEmpty()) {
            return new CarDto.RidePlan(goal.label(), null, null, missing, List.of());
        }

        var to = new KakaoMapClient.Point(goal.x(), goal.y());
        var spots = gatherSpots(source.meetPlace(), driver, riders.stream().map(pointById::get).toList());
        var drives = askDrives(driver, riders, pointById, spots, to, source);
        return new CarDto.RidePlan(goal.label(), gather(spots, driver, riders, pointById, to, drives),
                pickup(driver, riders, pointById, to, drives), missing,
                betterCars(driverId, source, riders, pointById, to, drives));
    }

    private CarDto.Spot goal(String region, String stayTitle) {
        var goal = kakaoMapClient.ready() ? travelService.goal(region, stayTitle) : null;
        if (goal == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 길을 찾을 수 없어요");
        return goal;
    }

    private record Place(String name, KakaoMapClient.Point point) {
    }

    // 모일 만한 곳: 이미 적어 둔 곳, 모두의 가운데와 운전자 가까이의 지하철역.
    // 타는 사람 집 가까운 역은 넣지 않는다(이름만 봐도 사는 동네가 드러난다)
    private List<Place> gatherSpots(String meetPlace, KakaoMapClient.Point driver, List<KakaoMapClient.Point> riders) {
        var spots = new ArrayList<Place>();
        if (meetPlace != null) {
            kakaoMapClient.find(meetPlace).ifPresent(point -> spots.add(new Place(meetPlace, point)));
        }
        var x = (driver.x() + riders.stream().mapToDouble(KakaoMapClient.Point::x).sum()) / (riders.size() + 1);
        var y = (driver.y() + riders.stream().mapToDouble(KakaoMapClient.Point::y).sum()) / (riders.size() + 1);
        kakaoMapClient.nearby("SW8", new KakaoMapClient.Point(x, y)).stream().limit(MAX_STATIONS)
                .forEach(station -> spots.add(new Place(station.name(), station.point())));
        kakaoMapClient.nearby("SW8", driver).stream().limit(1)
                .forEach(station -> spots.add(new Place(station.name(), station.point())));
        return spots;
    }

    private record Leg(KakaoMapClient.Point from, KakaoMapClient.Point to) {
    }

    // 필요한 길을 한꺼번에 묻는다. 못 찾은 길은 표에 없다
    private Map<Leg, Integer> askDrives(KakaoMapClient.Point driver, List<Long> riders,
                                        Map<Long, KakaoMapClient.Point> pointById, List<Place> spots,
                                        KakaoMapClient.Point goal, CarDto.RideSource source) {
        var legs = new ArrayList<Leg>();
        for (var rider : riders) {
            var from = pointById.get(rider);
            legs.add(new Leg(driver, from));
            legs.add(new Leg(from, goal));
            for (var other : riders) if (!other.equals(rider)) legs.add(new Leg(from, pointById.get(other)));
            for (var spot : spots) legs.add(new Leg(from, spot.point()));
            for (var other : source.seatsByDriver().keySet()) {
                if (pointById.containsKey(other)) legs.add(new Leg(pointById.get(other), from));
            }
        }
        for (var spot : spots) {
            legs.add(new Leg(driver, spot.point()));
            legs.add(new Leg(spot.point(), goal));
        }
        for (var other : source.seatsByDriver().keySet()) {
            if (pointById.containsKey(other)) legs.add(new Leg(pointById.get(other), goal));
        }
        return minutes(legs);
    }

    private Map<Leg, Integer> minutes(List<Leg> legs) {
        var asked = legs.stream().distinct().collect(Collectors.toMap(leg -> leg,
                leg -> CompletableFuture.supplyAsync(() -> driveMinutes(leg), applicationTaskExecutor)));
        var found = new LinkedHashMap<Leg, Integer>();
        asked.forEach((leg, answer) -> {
            var minutes = answer.join();
            if (minutes != null) found.put(leg, minutes);
        });
        return found;
    }

    private Integer driveMinutes(Leg leg) {
        if (Math.hypot(leg.from().x() - leg.to().x(), leg.from().y() - leg.to().y()) < SAME_PLACE_DEGREES) return 0;
        return kakaoMapClient.drive(leg.from(), leg.to()).map(drive -> Math.round(drive.seconds() / 60f)).orElse(null);
    }

    // 모두 같은 때 집을 나서면 언제 도착하나. 가장 늦게 온 사람을 기다렸다가 떠난다
    private static CarDto.Gather gather(List<Place> spots, KakaoMapClient.Point driver, List<Long> riders,
                                        Map<Long, KakaoMapClient.Point> pointById, KakaoMapClient.Point goal,
                                        Map<Leg, Integer> drives) {
        CarDto.Gather best = null;
        for (var spot : spots) {
            var come = drives.get(new Leg(driver, spot.point()));
            var go = drives.get(new Leg(spot.point(), goal));
            var walks = riders.stream().map(id -> drives.get(new Leg(pointById.get(id), spot.point()))).toList();
            if (come == null || go == null || walks.stream().anyMatch(Objects::isNull)) continue;
            var slowest = walks.stream().mapToInt(minutes -> (int) Math.ceil(minutes * TRANSIT_TIMES)).max().orElse(0);
            var total = Math.max(come, slowest) + go;
            if (best == null || total < best.minutes()) best = new CarDto.Gather(spot.name(), total, come + go);
        }
        return best;
    }

    // 태우는 차례를 모두 견줘 가장 빨리 도착하는 길
    private static CarDto.Pickup pickup(KakaoMapClient.Point driver, List<Long> riders,
                                        Map<Long, KakaoMapClient.Point> pointById, KakaoMapClient.Point goal,
                                        Map<Leg, Integer> drives) {
        CarDto.Pickup best = null;
        for (var order : orders(riders)) {
            var stops = new ArrayList<CarDto.PickupStop>();
            var now = 0;
            var at = driver;
            var found = true;
            for (var id : order) {
                var leg = drives.get(new Leg(at, pointById.get(id)));
                if (leg == null) {
                    found = false;
                    break;
                }
                now += leg;
                stops.add(new CarDto.PickupStop(id, now));
                now += STOP_MINUTES;
                at = pointById.get(id);
            }
            var last = drives.get(new Leg(at, goal));
            if (!found || last == null) continue;
            if (best == null || now + last < best.minutes()) best = new CarDto.Pickup(now + last, stops);
        }
        return best;
    }

    private static List<List<Long>> orders(List<Long> ids) {
        if (ids.isEmpty()) return List.of(List.of());
        var all = new ArrayList<List<Long>>();
        for (var first : ids) {
            for (var rest : orders(ids.stream().filter(id -> !id.equals(first)).toList())) {
                var order = new ArrayList<Long>();
                order.add(first);
                order.addAll(rest);
                all.add(order);
            }
        }
        return all;
    }

    // 다른 차가 태우면 덜 도는 사람. 돌아가는 시간 = 운전자→그 사람→숙소 에서 운전자→숙소 를 뺀 것
    private static List<CarDto.BetterCar> betterCars(Long driverId, CarDto.RideSource source, List<Long> riders,
                                                     Map<Long, KakaoMapClient.Point> pointById,
                                                     KakaoMapClient.Point goal, Map<Leg, Integer> drives) {
        var better = new ArrayList<CarDto.BetterCar>();
        for (var rider : riders) {
            var now = detour(pointById.get(driverId), pointById.get(rider), goal, drives);
            if (now == null) continue;
            source.seatsByDriver().entrySet().stream()
                    .filter(car -> !car.getKey().equals(driverId) && car.getValue() < SEATS)
                    .filter(car -> pointById.containsKey(car.getKey()))
                    .map(car -> {
                        var other = detour(pointById.get(car.getKey()), pointById.get(rider), goal, drives);
                        return other == null ? null : new CarDto.BetterCar(rider, car.getKey(), now - other);
                    })
                    .filter(Objects::nonNull)
                    .filter(car -> car.savedMinutes() >= WORTH_MOVING_MINUTES)
                    .max(Comparator.comparingInt(CarDto.BetterCar::savedMinutes))
                    .ifPresent(better::add);
        }
        return better;
    }

    private static Integer detour(KakaoMapClient.Point driver, KakaoMapClient.Point rider, KakaoMapClient.Point goal,
                                  Map<Leg, Integer> drives) {
        var come = drives.get(new Leg(driver, rider));
        var go = drives.get(new Leg(rider, goal));
        var straight = drives.get(new Leg(driver, goal));
        return come == null || go == null || straight == null ? null : come + go - straight;
    }

    // 숙소(없으면 방 지역) 둘레와 가는 길 끝쪽의 마트를 덜 돌아가는 순으로. 어디서 떠나는지 모르면 가까운 순
    public CarDto.Marts marts(Long tripId) {
        var source = carService.martSource(tripId);
        if (!kakaoMapClient.ready()) return new CarDto.Marts(null, List.of());
        var goal = travelService.goal(source.region(), source.stayTitle());
        if (goal == null) return new CarDto.Marts(null, List.of());
        var to = new KakaoMapClient.Point(goal.x(), goal.y());
        var from = source.from() == null ? null : kakaoMapClient.find(source.from()).orElse(null);

        var byId = new LinkedHashMap<String, KakaoMapClient.Place>();
        kakaoMapClient.nearby("MT1", to).forEach(mart -> byId.put(mart.id(), mart));
        if (from == null) {
            return new CarDto.Marts(goal.label(), byId.values().stream()
                    .map(mart -> CarDto.MartOnWay.of(mart, mart.distance(), null)).toList());
        }
        var nearGoal = List.copyOf(byId.keySet());
        kakaoMapClient.road(from, to).map(KakaoMapClient.Road::path).filter(path -> !path.isEmpty()).ifPresent(path -> {
            for (var part : NEAR_GOAL) {
                kakaoMapClient.nearby("MT1", path.get((int) ((path.size() - 1) * part))).stream().limit(2)
                        .forEach(mart -> byId.putIfAbsent(mart.id(), mart));
            }
        });
        var legs = new ArrayList<Leg>(List.of(new Leg(from, to)));
        byId.values().forEach(mart -> legs.addAll(List.of(new Leg(from, mart.point()), new Leg(mart.point(), to))));
        var drives = minutes(legs);
        return new CarDto.Marts(goal.label(), byId.values().stream()
                .map(mart -> {
                    var more = detour(from, mart.point(), to, drives);
                    // 길가에서 찾은 곳의 거리는 숙소가 아니라 그 길목에서 잰 것이라 보이지 않는다
                    var meters = nearGoal.contains(mart.id()) ? mart.distance() : null;
                    return CarDto.MartOnWay.of(mart, meters, more == null ? null : Math.max(0, more));
                })
                .sorted(Comparator.comparing(CarDto.MartOnWay::moreMinutes,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(MAX_MARTS).toList());
    }
}
