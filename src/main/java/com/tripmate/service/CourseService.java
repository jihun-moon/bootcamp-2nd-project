package com.tripmate.service;

import com.tripmate.component.KakaoMapClient;
import com.tripmate.dto.CarDto;
import com.tripmate.dto.CourseDto;
import com.tripmate.entity.ActivityStyle;
import com.tripmate.entity.CourseStop;
import com.tripmate.entity.Stay;
import com.tripmate.entity.Trip;
import com.tripmate.repository.CourseStopRepository;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.SurveyAnswerRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

// 여행 코스 추천. 설문의 "꼭 하고 싶은 것"에 든 낱말로 카카오맵에서 찾는다(AI 를 부르지 않는다).
// 식당·카페는 그날 구경할 곳에서 가까운 순이다. 정한 숙소, 없으면 방 지역 둘레에서 찾는다
@Service
public class CourseService {

    private static final int DAYS_WITHOUT_DATES = 2;
    private static final int MAX_WORDS = 4;
    private static final int MAX_OPTIONS = 4;
    private static final double METERS_PER_DEGREE = 111_000;
    // 하고 싶은 것 글에서 알아보는 낱말. 지도에서 그대로 찾아지는 것만
    private static final Pattern PLAY_WORDS = Pattern.compile("레일바이크|수목원|식물원|스키장|눈썰매장|빙어낚시|낚시|온천|"
            + "워터파크|수상레저|박물관|미술관|전망대|동물원|놀이공원|해수욕장|계곡|케이블카|루지|카트|서핑|등산|산책로|시장");

    private final TripRepository tripRepository;
    private final StayRepository stayRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final CourseStopRepository courseStopRepository;
    private final StayService stayService;
    private final TravelService travelService;
    private final KakaoMapClient kakaoMapClient;
    private final AsyncTaskExecutor applicationTaskExecutor;
    private final ApplicationEventPublisher events;

    public CourseService(TripRepository tripRepository, StayRepository stayRepository,
                         SurveyAnswerRepository surveyAnswerRepository, CourseStopRepository courseStopRepository,
                         StayService stayService, TravelService travelService, KakaoMapClient kakaoMapClient,
                         AsyncTaskExecutor applicationTaskExecutor, ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.stayRepository = stayRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.courseStopRepository = courseStopRepository;
        this.stayService = stayService;
        this.travelService = travelService;
        this.kakaoMapClient = kakaoMapClient;
        this.applicationTaskExecutor = applicationTaskExecutor;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<CourseDto.StopView> course(Long tripId) {
        return courseStopRepository.findByTripIdOrderByDayNoAscIdAsc(tripId).stream()
                .map(CourseDto.StopView::of).toList();
    }

    // 둘이 같이 저장해도 두 코스가 섞이지 않게 방 줄을 잠그고 통째로 바꾼다
    @Transactional
    public List<CourseDto.StopView> save(Long tripId, CourseDto.SaveRequest req) {
        var trip = tripRepository.lockById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        courseStopRepository.deleteAll(courseStopRepository.findByTripIdOrderByDayNoAscIdAsc(tripId));
        courseStopRepository.saveAll(req.stops().stream()
                .map(s -> new CourseStop(trip, s.day(), s.kind(), s.name(), s.address(), s.url(), s.x(), s.y()))
                .toList());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return course(tripId);
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        courseStopRepository.deleteAll(courseStopRepository.findByTripIdOrderByDayNoAscIdAsc(e.tripId()));
    }

    // 지도를 기다리는 동안 DB 커넥션을 붙잡지 않게 트랜잭션 밖에서 한다
    public CourseDto.Recommendation recommend(Long tripId) {
        var trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (trip.getDestination() == null || trip.getDestination().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "방 지역이 비어 있어요. 지역을 넣으면 코스를 짤 수 있어요");
        }
        stayService.countLinkRead(tripId);
        var stayTitle = stayRepository.findFirstByTripIdAndChosenTrue(tripId).map(Stay::getTitle).orElse(null);
        var base = kakaoMapClient.ready() ? travelService.goal(trip.getDestination(), stayTitle) : null;
        if (base == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 지도에서 찾을 수 없어요");
        }

        var words = playWords(tripId);
        var center = new KakaoMapClient.Point(base.x(), base.y());
        var playAsked = words.stream().map(word -> ask(word, center)).toList();
        var foodAsked = ask("맛집", center);
        var cafeAsked = ask("카페", center);
        var martAsked = ask("마트", center);

        var plan = plan(dayCount(trip));
        var plays = playOptions(words, playAsked.stream().map(CompletableFuture::join).toList(), base);
        var playSlots = count(plan, CourseStop.Kind.PLAY);
        var lunches = new Pool(only(foodAsked.join(), "FD6"), count(plan, CourseStop.Kind.LUNCH));
        var cafes = new Pool(only(cafeAsked.join(), "CE7"), count(plan, CourseStop.Kind.CAFE));
        var marts = new Pool(only(martAsked.join(), "MT1"), count(plan, CourseStop.Kind.MART));

        // 구경할 곳부터 정해야 그 가까이에서 밥집을 고른다
        var playByDay = new ArrayList<List<CourseDto.Option>>();
        for (int i = 0; i < playSlots; i++) playByDay.add(everyNth(plays, i, playSlots));
        var slots = new ArrayList<CourseDto.Slot>();
        for (var step : plan) {
            // 날마다 구경은 한 칸이라 며칠째가 곧 몇 번째 구경이다
            var playOptions = playByDay.get(step.day() - 1);
            var near = playOptions.isEmpty() ? new Near(base.label(), center) : Near.of(playOptions.get(0));
            var options = switch (step.kind()) {
                case PLAY -> playOptions;
                case LUNCH -> lunches.take(near);
                case CAFE -> cafes.take(near);
                // 장 본 것을 들고 다니지 않게 마트는 숙소 가까이에서
                case MART -> marts.take(new Near(base.label(), center));
            };
            if (options.isEmpty()) continue;
            slots.add(new CourseDto.Slot(step.day(), step.kind(), step.kind().getLabel(), options));
        }
        return new CourseDto.Recommendation(base.label(), slots);
    }

    private record Step(int day, CourseStop.Kind kind) {
    }

    // 첫날은 도착해서 점심·구경·장보기, 가운데 날은 구경·점심·카페, 마지막 날은 구경·점심 뒤 돌아온다. 날마다 구경은 한 곳
    private static List<Step> plan(int days) {
        var steps = new ArrayList<Step>();
        for (int day = 1; day <= days; day++) {
            List<CourseStop.Kind> kinds;
            if (days == 1) kinds = List.of(CourseStop.Kind.LUNCH, CourseStop.Kind.PLAY, CourseStop.Kind.CAFE);
            else if (day == 1) kinds = List.of(CourseStop.Kind.LUNCH, CourseStop.Kind.PLAY, CourseStop.Kind.MART);
            else if (day == days) kinds = List.of(CourseStop.Kind.PLAY, CourseStop.Kind.LUNCH);
            else kinds = List.of(CourseStop.Kind.PLAY, CourseStop.Kind.LUNCH, CourseStop.Kind.CAFE);
            for (var kind : kinds) steps.add(new Step(day, kind));
        }
        return steps;
    }

    private static int count(List<Step> plan, CourseStop.Kind kind) {
        return (int) plan.stream().filter(step -> step.kind() == kind).count();
    }

    private static int dayCount(Trip trip) {
        if (trip.getStartDate() == null) return DAYS_WITHOUT_DATES;
        var days = ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()) + 1;
        return (int) Math.min(CourseDto.MAX_DAYS, days);
    }

    private CompletableFuture<List<KakaoMapClient.Spot>> ask(String word, KakaoMapClient.Point center) {
        return CompletableFuture.supplyAsync(() -> kakaoMapClient.searchAround(word, center), applicationTaskExecutor);
    }

    private static List<KakaoMapClient.Spot> only(List<KakaoMapClient.Spot> spots, String groupCode) {
        return spots.stream().filter(spot -> groupCode.equals(spot.groupCode())).toList();
    }

    // 검색어마다 하나씩 번갈아 담아 비슷한 곳만 이어지지 않게. "수목원"으로 찾은 식당 같은 곳은 뺀다
    private static List<CourseDto.Option> playOptions(List<String> words, List<List<KakaoMapClient.Spot>> found,
                                                      CarDto.Spot base) {
        var options = new ArrayList<CourseDto.Option>();
        var seen = new HashSet<String>();
        var baseNear = new Near(base.label(), new KakaoMapClient.Point(base.x(), base.y()));
        var longest = found.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < longest; i++) {
            for (int w = 0; w < words.size(); w++) {
                if (i >= found.get(w).size()) continue;
                var spot = found.get(w).get(i);
                if (!spot.isPlay() || !seen.add(spot.id())) continue;
                options.add(option(spot, words.get(w) + " · " + baseNear.far(spot)));
            }
        }
        return options;
    }

    // 구경 칸이 셋이면 0·3·6번째, 1·4·7번째, 2·5·8번째로 갈라 칸끼리 겹치지 않게
    private static List<CourseDto.Option> everyNth(List<CourseDto.Option> options, int start, int step) {
        var picked = new ArrayList<CourseDto.Option>();
        for (int i = start; i < options.size() && picked.size() < MAX_OPTIONS; i += step) picked.add(options.get(i));
        return picked;
    }

    private static CourseDto.Option option(KakaoMapClient.Spot spot, String why) {
        return new CourseDto.Option(spot.name(), spot.address(), spot.pageUrl(), spot.x(), spot.y(), why);
    }

    // 어디에서 가까운지 재는 기준. 거리는 곧은 거리라 "쯤"을 붙인다
    private record Near(String label, KakaoMapClient.Point point) {

        static Near of(CourseDto.Option option) {
            return new Near(option.name(), new KakaoMapClient.Point(option.x(), option.y()));
        }

        double meters(KakaoMapClient.Spot spot) {
            var east = (spot.x() - point.x()) * Math.cos(Math.toRadians(point.y()));
            return Math.hypot(east, spot.y() - point.y()) * METERS_PER_DEGREE;
        }

        String far(KakaoMapClient.Spot spot) {
            var meters = meters(spot);
            if (meters < 100) return label + " 바로 옆";
            var far = meters < 1000 ? Math.round(meters / 100) * 100 + "m" : String.format("%.1fkm", meters / 1000);
            return label + "에서 " + far + "쯤";
        }
    }

    // 같은 종류 칸들이 나눠 쓰는 후보. 한 번 준 곳은 빼서 다른 날에 또 나오지 않는다
    private static class Pool {
        private final List<KakaoMapClient.Spot> left;
        private final int perSlot;

        Pool(List<KakaoMapClient.Spot> spots, int slots) {
            this.left = new ArrayList<>(spots);
            this.perSlot = slots == 0 ? 0 : Math.min(MAX_OPTIONS, Math.max(1, spots.size() / slots));
        }

        List<CourseDto.Option> take(Near near) {
            var picked = left.stream().sorted(Comparator.comparingDouble(near::meters)).limit(perSlot).toList();
            left.removeAll(picked);
            return picked.stream().map(spot -> option(spot, near.far(spot))).toList();
        }
    }

    // 설문의 "꼭 하고 싶은 것"에 든 낱말이 먼저, 모자라면 활동 성향에 맞는 것으로 채운다
    private List<String> playWords(Long tripId) {
        var surveys = surveyAnswerRepository.findByMemberTripId(tripId).stream()
                .filter(survey -> !survey.getMember().isDeparted()).toList();
        var words = new LinkedHashSet<String>();
        for (var survey : surveys) {
            var found = PLAY_WORDS.matcher(Objects.toString(survey.getWish(), ""));
            while (found.find()) words.add(found.group());
        }
        var outdoor = surveys.stream().filter(survey -> survey.getActivity() == ActivityStyle.OUTDOOR).count();
        var indoor = surveys.stream().filter(survey -> survey.getActivity() == ActivityStyle.INDOOR).count();
        if (outdoor > indoor) words.addAll(List.of("관광명소", "레일바이크", "전망대"));
        else if (indoor > outdoor) words.addAll(List.of("박물관", "식물원", "미술관"));
        else words.addAll(List.of("관광명소", "식물원", "박물관"));
        return words.stream().limit(MAX_WORDS).toList();
    }
}
