package com.tripmate.service;

import com.tripmate.dto.CarDto;
import com.tripmate.entity.CarMeet;
import com.tripmate.entity.Member;
import com.tripmate.entity.Ride;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.Stay;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AssignmentRepository;
import com.tripmate.repository.CarMeetRepository;
import com.tripmate.repository.RideRepository;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.SurveyAnswerRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// 차 나누기. 차 = 운전 칸에 들어간 사람. 사는 동네가 달라 차마다 가까운 곳에서 태워 가려고 나눈다.
// 아무도 안 고르면 저절로 고르게 나뉘어, 다른 차가 편한 사람만 한 번 누르면 된다.
// 기름값은 그 차에 탄 사람끼리 나눈다(SettleService)
@Service
public class CarService {

    // 승용차 한 대 5명(운전자 포함). 큰 차일 수도 있어 막지는 않고, 안 고른 사람을 넣을 때만 꽉 찬 차를 건너뛴다
    private static final int SEATS = 5;

    // 운전자 id -> 그 차에 탄 사람(운전자 포함), 따로 가는 사람. 정산과 이동 근거가 같이 쓴다
    public record Seating(Map<Long, Set<Long>> cars, Set<Long> separate) {

        // 운전자를 뺀 탄 사람, 번호 차례
        List<Long> riders(Long driverId) {
            return cars.get(driverId).stream().filter(id -> !id.equals(driverId)).sorted().toList();
        }
    }

    private final TripRepository tripRepository;
    private final AssignmentRepository assignmentRepository;
    private final RideRepository rideRepository;
    private final CarMeetRepository meetRepository;
    private final StayRepository stayRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final ApplicationEventPublisher events;

    public CarService(TripRepository tripRepository, AssignmentRepository assignmentRepository,
                      RideRepository rideRepository, CarMeetRepository meetRepository,
                      StayRepository stayRepository, SurveyAnswerRepository surveyAnswerRepository,
                      ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.assignmentRepository = assignmentRepository;
        this.rideRepository = rideRepository;
        this.meetRepository = meetRepository;
        this.stayRepository = stayRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public CarDto.Cars cars(Long tripId) {
        var trip = findTrip(tripId);
        var members = trip.getMembers();
        var seating = seat(tripId, members);
        var nameById = members.stream().collect(Collectors.toMap(Member::getId, Member::getName));
        var meetByDriver = meetRepository.findByDriverTripId(tripId).stream()
                .collect(Collectors.toMap(m -> m.getDriver().getId(), Function.identity()));

        var places = placeById(tripId, members);
        var cars = new ArrayList<CarDto.Car>();
        for (var driverId : seating.cars().keySet()) {
            var meet = meetByDriver.get(driverId);
            var meetTime = (meet == null) ? null : meet.getMeetTime();
            var meetPlace = (meet == null) ? null : meet.getMeetPlace();
            cars.add(new CarDto.Car(driverId, nameById.get(driverId), meetTime, meetPlace,
                    seating.riders(driverId)));
        }
        return new CarDto.Cars(cars, seating.separate().stream().sorted().toList(), chosenStayTitle(tripId),
                mart(trip, seating), members.stream().map(Member::getId).filter(id -> !places.containsKey(id)).toList());
    }

    // 사람마다 떠나는 동네. 차 있는 사람은 설문에 적은 곳, 나머지는 차 상자에서 적은 곳. 안 적은 사람은 빠진다
    private Map<Long, String> placeById(Long tripId, List<Member> members) {
        var places = new HashMap<Long, String>();
        for (var member : members) {
            if (member.getRideFrom() != null) places.put(member.getId(), member.getRideFrom());
        }
        var active = members.stream().map(Member::getId).collect(Collectors.toSet());
        for (var survey : surveyAnswerRepository.findByMemberTripId(tripId)) {
            var place = survey.getDeparture();
            var memberId = survey.getMember().getId();
            if (place != null && !place.isBlank() && active.contains(memberId)) places.put(memberId, place);
        }
        return places;
    }

    @Transactional(readOnly = true)
    public CarDto.RideFrom rideFrom(Long tripId, Long memberId) {
        return new CarDto.RideFrom(placeById(tripId, members(tripId)).get(memberId));
    }

    // 설문에 적은 곳이 있으면 그것이 먼저라 여기서는 설문 답도 같이 고친다
    @Transactional
    public CarDto.Cars changeRideFrom(Long tripId, Long memberId, String place) {
        var member = members(tripId).stream().filter(each -> each.getId().equals(memberId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var from = (place == null || place.isBlank()) ? null : place.strip();
        member.changeRideFrom(from);
        surveyAnswerRepository.findByMemberId(memberId).filter(survey -> survey.getDeparture() != null)
                .ifPresent(survey -> survey.changeDeparture(from));
        events.publishEvent(new TripChanged(tripId, TripChanged.CARS));
        return cars(tripId);
    }

    @Transactional(readOnly = true)
    public CarDto.RideSource rideSource(Long tripId, Long driverId) {
        var trip = findTrip(tripId);
        var seating = seat(tripId, trip.getMembers());
        if (!seating.cars().containsKey(driverId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var places = placeById(tripId, trip.getMembers());
        // 이 차와 다른 차 운전자만 있으면 된다
        places.keySet().removeIf(id -> !seating.cars().containsKey(id) && !seating.cars().get(driverId).contains(id));
        var seats = seating.cars().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, car -> car.getValue().size()));
        return new CarDto.RideSource(trip.getDestination(), chosenStayTitle(tripId), meetPlace(trip, driverId),
                seating.riders(driverId), places, seats);
    }

    // 마트에 들를 차가 떠나는 곳: 태우는 곳, 방 전체 모이는 곳, 운전자 출발 동네 차례
    @Transactional(readOnly = true)
    public CarDto.MartSource martSource(Long tripId) {
        var trip = findTrip(tripId);
        var seating = seat(tripId, trip.getMembers());
        String from = null;
        if (!seating.cars().isEmpty()) {
            var driverId = martDriver(tripId, seating);
            from = meetPlace(trip, driverId);
            if (from == null) from = placeById(tripId, trip.getMembers()).get(driverId);
        }
        return new CarDto.MartSource(trip.getDestination(), chosenStayTitle(tripId), from);
    }

    private String meetPlace(Trip trip, Long driverId) {
        return meetRepository.findByDriverId(driverId).map(CarMeet::getMeetPlace).orElse(trip.getMeetPlace());
    }

    @Transactional(readOnly = true)
    public Seating seating(Long tripId) {
        return seat(tripId, members(tripId));
    }

    // 지도에 찍을 곳: 모이는 곳, 차마다 태우는 곳, 정한 숙소(없으면 방 지역). 출발 동네는 본인과 방장만 보는 값이라 넣지 않는다
    @Transactional(readOnly = true)
    public CarDto.MapPlan mapPlan(Long tripId) {
        var trip = findTrip(tripId);
        var seating = seat(tripId, trip.getMembers());
        var mart = mart(trip, seating);
        var martDriver = (mart == null) ? null : mart.driverId();
        var stops = new ArrayList<CarDto.Stop>();
        var martCarPicksUp = false;
        for (var meet : meetRepository.findByDriverTripId(tripId)) {
            var driver = meet.getDriver();
            if (meet.getMeetPlace() == null || !seating.cars().containsKey(driver.getId())) continue;
            var viaMart = driver.getId().equals(martDriver);
            martCarPicksUp |= viaMart;
            stops.add(new CarDto.Stop(driver.getName() + " 차", meet.getMeetPlace(), viaMart));
        }
        // 마트에 들를 차가 태우는 곳을 따로 안 적었으면 방 전체가 모이는 곳에서 떠난다
        if (trip.getMeetPlace() != null) {
            stops.add(0, new CarDto.Stop("모이는 곳", trip.getMeetPlace(), martDriver != null && !martCarPicksUp));
        }
        return new CarDto.MapPlan(trip.getDestination(), chosenStayTitle(tripId), stops, mart);
    }

    // 차가 갈 곳. 숙소를 아직 안 정했으면 null
    @Transactional(readOnly = true)
    public String chosenStayTitle(Long tripId) {
        return stayRepository.findFirstByTripIdAndChosenTrue(tripId).map(Stay::getTitle).orElse(null);
    }

    private CarDto.Mart mart(Trip trip, Seating seating) {
        if (trip.getMartName() == null || seating.cars().isEmpty()) return null;
        return new CarDto.Mart(trip.getMartName(), trip.getMartX(), trip.getMartY(), martDriver(trip.getId(), seating));
    }

    // 들를 차를 사람에게 묻지 않는다. 장보기 맡은 사람이 탄 차, 그 사람이 없거나 따로 가면 첫 차
    private Long martDriver(Long tripId, Seating seating) {
        var shoppers = assignmentRepository.findByRoleTripIdOrderById(tripId).stream()
                .filter(assignment -> assignment.getRole().getKind() == RoleKind.GROCERY)
                .map(assignment -> assignment.getMember().getId())
                .collect(Collectors.toSet());
        return seating.cars().entrySet().stream()
                .filter(car -> !Collections.disjoint(car.getValue(), shoppers))
                .map(Map.Entry::getKey).findFirst()
                .orElseGet(() -> seating.cars().keySet().iterator().next());
    }

    @Transactional
    public CarDto.Cars stopAtMart(Long tripId, CarDto.MartRequest req) {
        findTrip(tripId).stopAtMart(req.name().strip(), req.x(), req.y());
        events.publishEvent(new TripChanged(tripId, TripChanged.CARS));
        return cars(tripId);
    }

    @Transactional
    public CarDto.Cars skipMart(Long tripId) {
        findTrip(tripId).skipMart();
        events.publishEvent(new TripChanged(tripId, TripChanged.CARS));
        return cars(tripId);
    }

    // driverId 가 null 이면 따로 가요
    @Transactional
    public CarDto.Cars chooseCar(Long tripId, Long memberId, Long driverId) {
        var members = members(tripId);
        var memberById = members.stream().collect(Collectors.toMap(Member::getId, Function.identity()));
        var member = memberById.get(memberId);
        if (member == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);

        var drivers = driverIds(tripId, members);
        if (drivers.contains(memberId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "운전하는 사람은 자기 차예요");
        }
        if (driverId != null && !drivers.contains(driverId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "운전하는 사람의 차만 고를 수 있어요");
        }

        var driver = (driverId == null) ? null : memberById.get(driverId);
        rideRepository.findByMemberId(memberId)
                .ifPresentOrElse(ride -> ride.changeTo(driver), () -> rideRepository.save(new Ride(member, driver)));
        events.publishEvent(new TripChanged(tripId, TripChanged.CARS));
        return cars(tripId);
    }

    @Transactional
    public CarDto.Cars updateMeet(Long tripId, Long driverId, CarDto.MeetRequest req) {
        var members = members(tripId);
        if (!driverIds(tripId, members).contains(driverId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);

        var driver = members.stream().filter(m -> m.getId().equals(driverId)).findFirst().orElseThrow();
        var place = (req.place() == null || req.place().isBlank()) ? null : req.place().strip();
        var meet = meetRepository.findByDriverId(driverId)
                .orElseGet(() -> meetRepository.save(new CarMeet(driver)));
        meet.change(req.time(), place);
        events.publishEvent(new TripChanged(tripId, TripChanged.CARS));
        return cars(tripId);
    }

    // 나간 사람이 고른 차, 그 사람 차를 고른 사람(다시 저절로 나뉜다), 그 사람 차의 태우는 곳을 지운다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        rideRepository.deleteAll(rideRepository.findByMemberIdOrDriverId(e.memberId(), e.memberId()));
        meetRepository.findByDriverId(e.memberId()).ifPresent(meetRepository::delete);
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        rideRepository.deleteAll(rideRepository.findByMemberTripId(e.tripId()));
        meetRepository.deleteAll(meetRepository.findByDriverTripId(e.tripId()));
    }

    private List<Member> members(Long tripId) {
        return findTrip(tripId).getMembers();
    }

    private Trip findTrip(Long tripId) {
        return tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Set<Long> driverIds(Long tripId, List<Member> members) {
        var active = members.stream().map(Member::getId).collect(Collectors.toSet());
        return assignmentRepository.findByRoleTripIdOrderById(tripId).stream()
                .filter(a -> a.getRole().getKind() == RoleKind.DRIVER)
                .map(a -> a.getMember().getId())
                .filter(active::contains)
                .collect(Collectors.toSet());
    }

    // 안 고른 사람은 들어온 순서대로 차를 번갈아(1번 차, 2번 차, 1번 차…), 고른 사람만 고른 차로 넣는다.
    // "지금 가장 적게 탄 차"로 넣지 않는 까닭: 그러면 한 사람이 옮길 때 안 고른 다른 사람 자리까지 바뀐다.
    // 운전자가 바뀌어 고른 차가 없어졌으면 안 고른 것으로 본다
    private Seating seat(Long tripId, List<Member> members) {
        var drivers = driverIds(tripId, members).stream().sorted().toList();
        var cars = new LinkedHashMap<Long, Set<Long>>();
        for (var driver : drivers) cars.put(driver, new HashSet<>(Set.of(driver)));
        var separate = new HashSet<Long>();
        if (drivers.isEmpty()) return new Seating(cars, separate);

        var pickByMember = new HashMap<Long, Ride>();
        for (var ride : rideRepository.findByMemberTripId(tripId)) {
            pickByMember.put(ride.getMember().getId(), ride);
        }
        var riders = members.stream().map(Member::getId).filter(id -> !cars.containsKey(id)).sorted().toList();
        for (var i = 0; i < riders.size(); i++) {
            var id = riders.get(i);
            var pick = pickByMember.get(id);
            if (pick != null && pick.getDriver() == null) {
                separate.add(id);
            } else if (pick != null && cars.containsKey(pick.getDriver().getId())) {
                cars.get(pick.getDriver().getId()).add(id);
            } else {
                carWithRoom(cars, drivers.get(i % drivers.size())).add(id);
            }
        }
        return new Seating(cars, separate);
    }

    // 차례인 차가 꽉 찼으면 자리 남은 첫 차로. 다 찼으면 차례 그대로(화면이 "5인승이면 넘어요"로 알린다)
    private static Set<Long> carWithRoom(Map<Long, Set<Long>> cars, Long turn) {
        if (cars.get(turn).size() < SEATS) return cars.get(turn);
        return cars.values().stream().filter(car -> car.size() < SEATS).findFirst().orElse(cars.get(turn));
    }
}
