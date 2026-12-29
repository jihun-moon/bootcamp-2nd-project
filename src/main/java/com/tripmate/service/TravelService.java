package com.tripmate.service;

import com.tripmate.component.FuelPriceClient;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.dto.CarDto;
import com.tripmate.dto.TravelDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

// 운전·회비 근거. 차마다 출발 동네 → 방 지역 길을 찾아 거리·시간·통행료·기름값을 내고,
// 운전 칸에 들어간 차만 모아 왕복으로 1인 교통비를 낸다. 총무가 회비를 걷을 때 근거로 쓴다
@Service
public class TravelService {

    private static final Logger log = LoggerFactory.getLogger(TravelService.class);

    // 이보다 오래 혼자 운전하면 교대할 사람을 정해 두라고 알린다
    private static final int LONG_DRIVE_MINUTES = 120;
    private static final int ROUND_TRIP = 2;
    // 숙소를 찾을 때 후보마다 길을 묻는 출발 동네 수. 길찾기 하루 한도를 아낀다
    private static final int MAX_DEPARTURES = 3;
    private static final int METERS_PER_KM = 1000;
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int MINUTES_PER_HOUR = 60;

    private final KakaoMapClient kakaoMapClient;
    private final FuelPriceClient fuelPriceClient;
    private final int kmPerLiter;
    private final AsyncTaskExecutor applicationTaskExecutor;

    public TravelService(KakaoMapClient kakaoMapClient, FuelPriceClient fuelPriceClient,
                         @Value("${tripmate.fuel.km-per-liter}") int kmPerLiter,
                         AsyncTaskExecutor applicationTaskExecutor) {
        this.kakaoMapClient = kakaoMapClient;
        this.fuelPriceClient = fuelPriceClient;
        this.kmPerLiter = kmPerLiter;
        this.applicationTaskExecutor = applicationTaskExecutor;
    }

    public TravelDto.Summary estimate(TravelDto.Plan plan) {
        if (!kakaoMapClient.ready()) {
            // 화면에는 사용자 말만. 설정 까닭은 개발자가 보는 로그에 남긴다
            log.warn("카카오 REST 키가 없어 이동 근거를 건너뜀(secrets.properties 의 KAKAO_CLIENT_ID)");
            return TravelDto.Summary.unavailable("지금은 길을 찾을 수 없어서 교통비를 계산하지 못했어요. 잠시 뒤 다시 눌러 주세요.");
        }
        if (plan.cars().isEmpty()) {
            return TravelDto.Summary.unavailable("아직 차를 가져가는 사람이 없어요. 차가 있는 친구가 설문에 출발 동네를 적으면 계산돼요.");
        }
        // 기름값·출발 동네·도착지는 서로 기다릴 일이 없어 한꺼번에 묻는다. 차례로 물으면 배포 뒤 첫 계산이 4초 넘게 걸린다
        var priceAsked = CompletableFuture.supplyAsync(fuelPriceClient::gasoline, applicationTaskExecutor);
        var startsAsked = plan.cars().stream()
                .map(car -> CompletableFuture.supplyAsync(() -> findStart(car), applicationTaskExecutor))
                .toList();
        var goal = goal(plan.destination(), plan.stayTitle());
        if (goal == null) return TravelDto.Summary.unavailable(noGoalMessage(plan.destination()));
        var to = new KakaoMapClient.Point(goal.x(), goal.y());
        var routesAsked = startsAsked.stream()
                .map(asked -> asked.thenApplyAsync(start -> findDrive(start, to), applicationTaskExecutor))
                .toList();

        var price = priceAsked.join();
        var legs = routesAsked.stream().map(CompletableFuture::join)
                .map(route -> leg(route, price.wonPerLiter(), plan.riders().get(route.car().memberId())))
                .toList();
        var driving = legs.stream().filter(l -> l.driver() && l.km() != null).toList();

        var tips = new ArrayList<String>();
        Integer perPerson = null;
        Integer perPassenger = null;
        if (driving.isEmpty()) {
            var hasDriver = legs.stream().anyMatch(TravelDto.Leg::driver);
            tips.add(hasDriver ? "운전하는 친구의 출발 동네를 알면 1인 교통비가 나와요." : "운전할 사람이 정해지면 1인 교통비가 나와요.");
        } else {
            var total = driving.stream().mapToInt(l -> (l.fuel() + l.toll()) * ROUND_TRIP).sum();
            perPerson = Money.roundUpToHundred((double) total / plan.memberCount());
            // 모두 합쳐 나눈 값. 차가 둘 이상이면 화면은 leg 마다의 perRider(그 차에 탄 사람끼리)를 쓴다
            var passengers = plan.memberCount() - driving.size();
            if (passengers > 0) perPassenger = Money.roundUpToHundred((double) total / passengers);
        }
        // 차가 여럿이어도 같은 말을 되풀이하지 않게 한 줄로
        var longDrivers = driving.stream()
                .filter(l -> l.minutes() > LONG_DRIVE_MINUTES)
                .map(TravelDto.Leg::name).collect(Collectors.joining("·"));
        if (!longDrivers.isEmpty()) {
            tips.add(longDrivers + " 차는 편도 " + duration(LONG_DRIVE_MINUTES) + " 넘게 걸려요. 교대할 사람을 정해 두세요.");
        }

        return new TravelDto.Summary(null, goal.label(), legs, perPerson, perPassenger,
                price.wonPerLiter(), price.source(), kmPerLiter, tips);
    }

    private static String noGoalMessage(String region) {
        if (region == null || region.isBlank()) return "방 지역이 비어 있어요. 방장이 지역을 넣으면 계산할 수 있어요.";
        return "방 지역 '" + region + "' 을 지도에서 찾지 못했어요.";
    }

    // 지도에 찍을 좌표. 같은 곳이면 이름을 한 줄로 모은다("모이는 곳 · 재현 차")
    public CarDto.TripMap map(CarDto.MapPlan plan) {
        var labelByPoint = new LinkedHashMap<KakaoMapClient.Point, String>();
        var viaMart = new HashSet<KakaoMapClient.Point>();
        for (var stop : plan.stops()) {
            var point = kakaoMapClient.find(stop.place()).orElse(null);
            if (point == null) continue;
            labelByPoint.merge(point, stop.label(), (one, other) -> one + " · " + other);
            if (stop.viaMart()) viaMart.add(point);
        }
        var goal = goal(plan.region(), plan.stayTitle());
        var stops = labelByPoint.entrySet().stream()
                .map(e -> start(e.getValue(), e.getKey(), goal, viaMart.contains(e.getKey()) ? plan.mart() : null))
                .toList();
        return new CarDto.TripMap(goal, stops);
    }

    // mart 가 있으면 들렀다 가는 길. 들러 가는 길을 못 찾으면 곧장 가는 길로 둔다
    private CarDto.Start start(String label, KakaoMapClient.Point from, CarDto.Spot goal, CarDto.Mart mart) {
        if (goal == null) return new CarDto.Start(label, from.x(), from.y(), null, null);
        var to = new KakaoMapClient.Point(goal.x(), goal.y());
        var straight = kakaoMapClient.road(from, to).map(TravelService::way).orElse(null);
        if (mart != null && straight != null) {
            var stop = new KakaoMapClient.Point(mart.x(), mart.y());
            var via = kakaoMapClient.roadVia(from, stop, to).map(TravelService::way).orElse(null);
            if (via != null) {
                var more = Math.max(0, via.minutes() - straight.minutes());
                return new CarDto.Start(label, from.x(), from.y(), via, more);
            }
        }
        return new CarDto.Start(label, from.x(), from.y(), straight, null);
    }

    private static CarDto.Way way(KakaoMapClient.Road road) {
        return new CarDto.Way(toKm(road.meters()), toMinutes(road.seconds()), road.roadNames(), road.path());
    }

    private static int toKm(int meters) {
        return Math.round((float) meters / METERS_PER_KM);
    }

    private static int toMinutes(int seconds) {
        return Math.round((float) seconds / SECONDS_PER_MINUTE);
    }

    // 정한 숙소를 지도에서 못 찾으면 방 지역으로
    CarDto.Spot goal(String region, String stayTitle) {
        var stay = staySpot(region, stayTitle);
        if (stay.isPresent()) return stay.get();
        if (region == null || region.isBlank()) return null;
        return kakaoMapClient.find(region).map(point -> spot(region, point)).orElse(null);
    }

    Optional<CarDto.Spot> staySpot(String region, String stayTitle) {
        return kakaoMapClient.findStay(stayTitle, region).map(found -> spot(stayTitle, found.point()));
    }

    // 차마다 편도 분의 평균. 어느 동네에서 얼마인지는 내보내지 않는다. 출발 동네나 길을 못 찾으면 null
    Integer averageMinutes(TravelDto.Plan plan, KakaoMapClient.Point to) {
        var seconds = plan.cars().stream().map(TravelDto.Car::departure).filter(Objects::nonNull)
                .distinct().limit(MAX_DEPARTURES)
                .flatMap(departure -> kakaoMapClient.find(departure).stream())
                .flatMap(from -> kakaoMapClient.drive(from, to).stream())
                .mapToInt(KakaoMapClient.Drive::seconds)
                .average();
        return seconds.isEmpty() ? null : (int) Math.round(seconds.getAsDouble() / SECONDS_PER_MINUTE);
    }

    private static CarDto.Spot spot(String label, KakaoMapClient.Point point) {
        return new CarDto.Spot(label, point.x(), point.y());
    }

    // 지도에서 찾은 만큼만 채운다. 출발 동네를 못 찾으면 from 이, 길을 못 찾으면 drive 가 null
    private record Route(TravelDto.Car car, KakaoMapClient.Point from, KakaoMapClient.Drive drive) {
    }

    private Route findStart(TravelDto.Car car) {
        var from = Optional.ofNullable(car.departure()).flatMap(kakaoMapClient::find).orElse(null);
        return new Route(car, from, null);
    }

    private Route findDrive(Route start, KakaoMapClient.Point to) {
        if (start.from() == null) return start;
        return new Route(start.car(), start.from(), kakaoMapClient.drive(start.from(), to).orElse(null));
    }

    private TravelDto.Leg leg(Route route, int wonPerLiter, List<Long> riders) {
        var car = route.car();
        if (car.departure() == null) return TravelDto.Leg.missing(car, "설문에 출발 동네가 없어요");
        if (route.from() == null) return TravelDto.Leg.missing(car, "출발 동네를 지도에서 찾지 못했어요");
        var drive = route.drive();
        if (drive == null) return TravelDto.Leg.missing(car, "길을 찾지 못했어요");

        var fuel = Money.roundUpToHundred((double) drive.meters() / METERS_PER_KM / kmPerLiter * wonPerLiter);
        // 이 차 왕복을 이 차에 탄 사람끼리 나눈다. 차를 안 나눴으면(운전 칸이 비었으면) null 이고 화면은 모두 나눈 값을 쓴다
        Integer perRider = null;
        Integer perPassenger = null;
        var carRiders = (riders == null) ? List.<Long>of() : riders;
        if (car.driving() && riders != null) {
            var carTotal = (fuel + drive.toll()) * ROUND_TRIP;
            var peopleInCar = carRiders.size() + 1;   // 운전자 포함
            perRider = Money.roundUpToHundred((double) carTotal / peopleInCar);
            if (!carRiders.isEmpty()) perPassenger = Money.roundUpToHundred((double) carTotal / carRiders.size());
        }
        return new TravelDto.Leg(car.memberId(), car.name(), car.driving(),
                toKm(drive.meters()), toMinutes(drive.seconds()),
                drive.toll(), fuel, null, carRiders, perRider, perPassenger);
    }

    private static String duration(int minutes) {
        var rest = minutes % MINUTES_PER_HOUR;
        return (minutes / MINUTES_PER_HOUR) + "시간" + (rest == 0 ? "" : " " + rest + "분");
    }
}
