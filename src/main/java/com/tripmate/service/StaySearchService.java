package com.tripmate.service;

import com.tripmate.component.ClaudeClient;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.dto.StayDto;
import com.tripmate.dto.TravelDto;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Member;
import com.tripmate.entity.Stay;
import com.tripmate.entity.Trip;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

// 링크가 없어도 숙소 후보를 찾는다. AI 는 적은 말을 지도 검색어로 바꾸기만 하고, 장소는 카카오맵에서만 온다
// (AI 가 없는 숙소를 지어내지 않게). 이동 시간은 서버가 세고 출발 동네는 AI 에 보내지 않는다
@Service
public class StaySearchService {

    private static final int MAX_PLACES = 6;
    private static final int MAX_MAP_STAYS = 10;
    private static final int MAX_PICKS = 3;
    private static final int GROUP_SIZE = 8;   // 이 인원부터는 단체 숙소도 찾는다
    private static final int MAX_WORDS = 3;
    private static final int MAX_WORD_LENGTH = 20;
    // AI 가 없을 때 조건마다 쓰는 검색어. 지도는 이름과 종류로만 찾아 "화장실 2개" 같은 말은 안 통한다
    private static final Map<Amenity, String> WORD_BY_AMENITY = Map.of(
            Amenity.DETACHED, "독채펜션", Amenity.PRIVATE_BBQ, "바베큐펜션", Amenity.HEATED_POOL, "풀빌라",
            Amenity.KARAOKE, "단체펜션", Amenity.ROOMS_3_PLUS, "단체펜션", Amenity.BATHS_2_PLUS, "단체펜션",
            Amenity.BARRIER_FREE, "호텔");
    private static final String AI_SYSTEM = """
            친구들이 원하는 숙소를 적은 말을 지도 앱의 숙소 검색어로 바꾼다.
            words: 숙소 종류를 나타내는 짧은 검색어 1~3개. 원하는 것에 가장 가까운 것부터.
            지도는 이름과 종류로만 찾으니 "독채펜션", "풀빌라", "글램핑", "한옥스테이", "키즈펜션" 같은 낱말만 쓴다.
            지역 이름, 가격, 인원, 실제 숙소 이름은 쓰지 않는다. 숙소와 상관없는 말이면 "펜션" 하나만.
            """;

    private final StayService stayService;
    private final RoleService roleService;
    private final TravelService travelService;
    private final TripRepository tripRepository;
    private final StayRepository stayRepository;
    private final KakaoMapClient kakaoMapClient;
    private final ClaudeClient claude;
    private final JsonMapper jsonMapper;
    private final AsyncTaskExecutor applicationTaskExecutor;

    public StaySearchService(StayService stayService, RoleService roleService, TravelService travelService,
                             TripRepository tripRepository, StayRepository stayRepository,
                             KakaoMapClient kakaoMapClient, ClaudeClient claude, JsonMapper jsonMapper,
                             AsyncTaskExecutor applicationTaskExecutor) {
        this.stayService = stayService;
        this.roleService = roleService;
        this.travelService = travelService;
        this.tripRepository = tripRepository;
        this.stayRepository = stayRepository;
        this.kakaoMapClient = kakaoMapClient;
        this.claude = claude;
        this.jsonMapper = jsonMapper;
        this.applicationTaskExecutor = applicationTaskExecutor;
    }

    public StayDto.SearchResult search(Long tripId, Member me, String wish) {
        checkCanSearch(tripId);
        return findPlaces(tripId, searchWords(me, wish, List.of(KakaoMapClient.stayWord(wish))));
    }

    // 방 비서는 검색어를 스스로 정해 오므로 AI 를 한 번 더 부르지 않는다
    public StayDto.SearchResult searchByWords(Long tripId, List<String> words) {
        checkCanSearch(tripId);
        return findPlaces(tripId, words);
    }

    // 아무것도 안 적어도 설문에 맞는 세 곳을 고른다. 꼭 원하는 사람이 많은 조건이 이름에 있는 곳, 그다음 가까운 곳부터.
    // 이미 보여 준 곳과 후보에 올린 곳은 빼서 "다른 곳 보기"가 늘 새 곳을 준다
    public StayDto.Recommendation recommend(Long tripId, Member me, StayDto.RecommendRequest req) {
        checkCanSearch(tripId);
        var board = stayService.board(tripId);
        var plan = roleService.travelPlan(tripId);
        var musts = musts(board);
        var words = (req.words() == null || req.words().isEmpty())
                ? searchWords(me, wishOf(musts, plan.memberCount()), plainWords(musts, plan.memberCount()))
                : req.words();

        var skip = new HashSet<String>(req.seen() == null ? List.of() : req.seen());
        board.stays().forEach(stay -> skip.add(stay.url()));
        var byWanted = Comparator.comparingLong(
                (KakaoMapClient.Place place) -> wantedCount(place, board, musts)).reversed();
        var left = placesFor(region(tripId), words).stream()
                .filter(place -> !skip.contains(place.pageUrl()))
                .sorted(byWanted)
                .toList();

        // 길찾기가 느려 앞의 몇 곳만 시간을 잰 뒤 가까운 곳을 앞에 둔다. 시간을 못 잰 곳은 뒤로
        var near = left.stream().limit(MAX_PLACES).toList();
        var views = withMinutes(near, plan);
        var viewById = new LinkedHashMap<String, StayDto.PlaceView>();
        for (int i = 0; i < near.size(); i++) viewById.put(near.get(i).id(), views.get(i));
        var picks = near.stream()
                .sorted(byWanted.thenComparing(place -> viewById.get(place.id()).minutes(),
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(MAX_PICKS)
                .map(place -> new StayDto.Pick(viewById.get(place.id()),
                        fits(place, musts).stream().map(Amenity::getLabel).toList()))
                .toList();
        return new StayDto.Recommendation(words, picks, left.size() > picks.size());
    }

    // 한 명이라도 꼭 원하는 조건. 원하는 사람이 많은 것부터
    private static List<Amenity> musts(StayDto.Board board) {
        return board.preferences().entrySet().stream()
                .filter(entry -> entry.getValue().mustCount() > 0)
                .sorted(Comparator.comparingLong(
                        (Map.Entry<Amenity, StayDto.Preference> entry) -> entry.getValue().mustCount()).reversed())
                .map(Map.Entry::getKey)
                .toList();
    }

    private static List<Amenity> fits(KakaoMapClient.Place place, List<Amenity> musts) {
        var inName = Amenity.guess(place.name());
        return musts.stream().filter(inName::contains).toList();
    }

    private static long wantedCount(KakaoMapClient.Place place, StayDto.Board board, List<Amenity> musts) {
        return fits(place, musts).stream().mapToLong(amenity -> board.preferences().get(amenity).mustCount()).sum();
    }

    // AI 에 보내는 글. 누가 원하는지와 출발 동네는 넣지 않는다. "독채, 온수풀 있는 숙소. 모두 8명"
    private static String wishOf(List<Amenity> musts, int people) {
        var wanted = musts.stream().map(Amenity::getLabel).collect(Collectors.joining(", "));
        return (wanted.isEmpty() ? "편하게 묵을 숙소" : wanted + " 있는 숙소. 앞에 적은 조건일수록 중요") + ". 모두 " + people + "명";
    }

    private static List<String> plainWords(List<Amenity> musts, int people) {
        var words = musts.stream().map(WORD_BY_AMENITY::get).collect(Collectors.toCollection(ArrayList::new));
        if (people >= GROUP_SIZE) words.add("단체펜션");
        if (words.isEmpty()) words.add("펜션");
        return words.stream().distinct().limit(MAX_WORDS).toList();
    }

    private void checkCanSearch(Long tripId) {
        requireMap();
        var region = region(tripId);
        if (region == null || region.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "방 지역이 비어 있어요. 방장이 지역을 넣으면 찾을 수 있어요");
        }
        stayService.countLinkRead(tripId);
    }

    private StayDto.SearchResult findPlaces(Long tripId, List<String> words) {
        var places = placesFor(region(tripId), words).stream().limit(MAX_PLACES).toList();
        return new StayDto.SearchResult(words, withMinutes(places, roleService.travelPlan(tripId)));
    }

    // 검색어마다 찾은 곳을 이어 붙인다. 겹친 곳은 한 번만
    private List<KakaoMapClient.Place> placesFor(String region, List<String> words) {
        var placeById = new LinkedHashMap<String, KakaoMapClient.Place>();
        for (var word : words) {
            kakaoMapClient.searchStays(region + " " + word).forEach(place -> placeById.putIfAbsent(place.id(), place));
        }
        return List.copyOf(placeById.values());
    }

    // 길찾기 한 번이 0.5초쯤이라 후보를 차례로 물으면 10초가 넘는다. 후보마다 동시에 묻는다
    private List<StayDto.PlaceView> withMinutes(List<KakaoMapClient.Place> places, TravelDto.Plan plan) {
        var asked = places.stream()
                .map(place -> CompletableFuture.supplyAsync(
                        () -> StayDto.PlaceView.of(place, travelService.averageMinutes(plan, place.point())),
                        applicationTaskExecutor))
                .toList();
        return asked.stream().map(CompletableFuture::join).toList();
    }

    // 후보마다 지도 자리와 차로 걸리는 시간. 지도에서 못 찾은 숙소는 뺀다(엉뚱한 자리에 찍지 않게)
    public List<StayDto.MapSpot> map(Long tripId) {
        var plan = roleService.travelPlan(tripId);
        var asked = stayRepository.findByTripIdOrderById(tripId).stream().limit(MAX_MAP_STAYS)
                .map(stay -> CompletableFuture.supplyAsync(() -> mapSpot(stay, plan), applicationTaskExecutor))
                .toList();
        return asked.stream().map(CompletableFuture::join).flatMap(Optional::stream).toList();
    }

    private Optional<StayDto.MapSpot> mapSpot(Stay stay, TravelDto.Plan plan) {
        return travelService.staySpot(plan.destination(), stay.getTitle()).map(spot -> {
            var minutes = travelService.averageMinutes(plan, new KakaoMapClient.Point(spot.x(), spot.y()));
            return new StayDto.MapSpot(stay.getId(), spot.label(), spot.x(), spot.y(), minutes);
        });
    }

    // 정한 숙소 둘레. 숙소를 지도에서 못 찾으면 방 지역 가운데서 찾고, 화면이 center.label 로 어디 기준인지 밝힌다
    public StayDto.Nearby nearby(Long tripId, StayDto.NearbyKind kind) {
        requireMap();
        var stayTitle = stayRepository.findFirstByTripIdAndChosenTrue(tripId).map(Stay::getTitle).orElse(null);
        if (stayTitle == null) return new StayDto.Nearby(null, List.of());
        var center = travelService.goal(region(tripId), stayTitle);
        if (center == null) return new StayDto.Nearby(null, List.of());
        var places = kakaoMapClient.nearby(kind.getCode(), new KakaoMapClient.Point(center.x(), center.y())).stream()
                .map(place -> StayDto.PlaceView.of(place, null))
                .toList();
        return new StayDto.Nearby(center, places);
    }

    private String region(Long tripId) {
        return tripRepository.findById(tripId).map(Trip::getDestination).orElse(null);
    }

    private void requireMap() {
        if (kakaoMapClient.ready()) return;
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 지도에서 찾을 수 없어요. 링크를 붙여 주세요");
    }

    // AI 가 꺼져 있거나 실패하거나 한도(429)에 걸리면 규칙으로 고른 검색어(plain)로 찾는다
    private List<String> searchWords(Member me, String wish, List<String> plain) {
        if (!claude.enabled()) return plain;
        try {
            var words = askAi(me, wish);
            return words.isEmpty() ? plain : words;
        } catch (RestClientException | JacksonException | ResponseStatusException e) {
            return plain;
        }
    }

    // -> { "words": ["독채펜션", "풀빌라"] }
    private List<String> askAi(Member me, String wish) {
        var body = claude.newRequest(200, AI_SYSTEM);
        var output = body.putObject("output_config");
        output.put("effort", "low");
        var format = output.putObject("format");
        format.put("type", "json_schema");
        format.set("schema", jsonMapper.readTree("""
                { "type": "object", "additionalProperties": false, "required": ["words"],
                  "properties": { "words": { "type": "array", "items": { "type": "string" } } } }
                """));
        var message = body.putArray("messages").addObject();
        message.put("role", "user");
        message.put("content", wish);

        var reply = claude.send(me, body);
        if (!"end_turn".equals(reply.path("stop_reason").asString())) return List.of();
        var words = new ArrayList<String>();
        for (var word : jsonMapper.readTree(ClaudeClient.textOf(reply)).path("words")) {
            var text = word.asString().strip();
            if (!text.isEmpty() && text.length() <= MAX_WORD_LENGTH && words.size() < MAX_WORDS) words.add(text);
        }
        return words;
    }
}
