package com.tripmate.component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

// 카카오 로컬(동네 이름 → 좌표, 숙소 이름 → 장소 페이지)과 카카오모빌리티 길찾기(좌표 → 거리·시간·통행료).
// 둘 다 로그인에 쓰는 같은 REST API 키로 부른다. 콘솔에서 카카오맵·길찾기를 켜 둬야 한다.
// 이동 근거는 있으면 좋은 것이라 키가 없거나 실패하면 빈 값을 주고 화면은 그대로 둔다
@Component
public class KakaoMapClient {

    private static final String UNSET = "unset";
    private static final String ADDRESS_URL =
            "https://dapi.kakao.com/v2/local/search/address.json?query={query}&size=1";
    private static final String KEYWORD_URL =
            "https://dapi.kakao.com/v2/local/search/keyword.json?query={query}&size=1";
    // AD5 = 숙박. 펜션 이름이 식당·카페와 겹쳐도 숙소만 나온다
    private static final String STAY_URL =
            "https://dapi.kakao.com/v2/local/search/keyword.json?query={query}&category_group_code=AD5&size=5";
    private static final String STAY_LIST_URL =
            "https://dapi.kakao.com/v2/local/search/keyword.json?query={query}&category_group_code=AD5&size=15";
    // 반경 10km 안을 가까운 순으로
    private static final String NEARBY_URL = "https://dapi.kakao.com/v2/local/search/category.json"
            + "?category_group_code={code}&x={x}&y={y}&radius=10000&sort=distance&size=5";
    // 여행 코스. 한 점 둘레 20km(카카오가 받는 최대) 안에서 낱말로 찾는다
    private static final String AROUND_URL =
            "https://dapi.kakao.com/v2/local/search/keyword.json?query={query}&x={x}&y={y}&radius=20000&size=15";
    private static final Pattern STAY_WORDS = Pattern.compile(
            "펜션|풀빌라|독채|민박|호텔|모텔|리조트|콘도|게스트하우스|글램핑|캠핑장|카라반|한옥|스테이|하우스|빌라");
    private static final String DIRECTIONS_URL =
            "https://apis-navi.kakaomobility.com/v1/directions?origin={origin}&destination={destination}&summary=true";
    // 도로 이름과 좌표까지 받는다. 답이 커서 지도에 길을 그릴 때만 쓴다
    private static final String ROAD_URL =
            "https://apis-navi.kakaomobility.com/v1/directions?origin={origin}&destination={destination}&summary=false";
    private static final String VIA_ROAD_URL = ROAD_URL + "&waypoints={waypoint}";
    // 먼 길은 좌표가 수천 개다. 작은 지도에서는 이만큼이면 도로 모양이 그대로 보인다
    private static final int MAX_PATH_POINTS = 200;
    private static final int MAX_ROAD_NAMES = 3;
    // 동네 이름 기억 칸. 차면 통째로 비우고 다시 모은다. 방마다 쓰는 동네 이름은 몇 개 안 돼 금방 다시 찬다
    private static final int CACHE_SIZE = 500;
    // 길찾기는 하루 호출 수가 정해져 있고(1만 번) 방 하나가 숙소 후보·마트까지 스무 줄쯤 써서 더 많이 기억한다
    private static final int DRIVE_CACHE_SIZE = 5_000;
    // 출발지(105)나 도착지(106) 앞 도로가 사고나 공사로 지금만 막혔다. 풀리면 길이 다시 나온다
    private static final Set<Integer> CLOSED_NOW = Set.of(105, 106);

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Point(double x, double y) {
        String param() { return x + "," + y; }
    }

    public record Drive(int meters, int seconds, int toll) {
    }

    // 지도에 그릴 길. roadNames 는 많이 달리는 도로를 지나는 차례로
    public record Road(int meters, int seconds, List<String> roadNames, List<Point> path) {
    }

    // { "documents": [ { "address_name": "경기 가평군", "x": "127.5096", "y": "37.8315" } ] }
    // 좌표가 글자("127.5096")로 와도 Jackson 이 double 로 바꿔 담는다
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Places(List<Point> documents) {
    }

    // { "documents": [ { "id": "175882170", "place_name": "브룩스펜션", "address_name": "경기 가평군 가평읍 ...",
    //     "x": "127.51", "y": "37.83" } ] }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Stay(String id, @JsonProperty("place_name") String name,
            @JsonProperty("address_name") String address, double x, double y) {
        // 장소 소개 페이지. og:image 에 대표 사진이 있다
        public String pageUrl() { return "https://place.map.kakao.com/" + id; }
        public Point point() { return new Point(x, y); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Stays(List<Stay> documents) {
    }

    // { "documents": [ { "id": "8", "place_name": "가평 하나로마트", "address_name": "경기 가평군 ...",
    //     "x": "127.51", "y": "37.83", "distance": "820" } ] }   distance(m)는 좌표를 준 검색에만 있다
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Place(String id, @JsonProperty("place_name") String name,
            @JsonProperty("address_name") String address, double x, double y, Integer distance) {
        public String pageUrl() { return "https://place.map.kakao.com/" + id; }
        public Point point() { return new Point(x, y); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PlaceList(List<Place> documents) {
    }

    // { "documents": [ { "id": "8", "place_name": "가평 수목원", "address_name": "경기 가평군 ...", "x": "127.51", "y": "37.83",
    //     "category_name": "여행 > 관광,명소 > 수목원,식물원", "category_group_code": "AT4" } ] }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Spot(String id, @JsonProperty("place_name") String name,
            @JsonProperty("address_name") String address, double x, double y,
            @JsonProperty("category_name") String category, @JsonProperty("category_group_code") String groupCode) {
        public String pageUrl() { return "https://place.map.kakao.com/" + id; }

        // AT4 관광명소, CT1 문화시설. 공원·레일바이크·스키장은 묶음 코드가 없을 수 있어 분류 이름으로도 본다(AD5 는 숙박)
        public boolean isPlay() {
            if ("AT4".equals(groupCode) || "CT1".equals(groupCode)) return true;
            if (category == null || "AD5".equals(groupCode)) return false;
            return category.startsWith("여행") || category.startsWith("스포츠,레저");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SpotList(List<Spot> documents) {
    }

    // { "routes": [ { "result_code": 0,
    //   "summary": { "distance": 62310, "duration": 4210, "fare": { "toll": 3200 } } } ] }
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Directions(List<Route> routes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Route(@JsonProperty("result_code") int resultCode, Summary summary, List<Section> sections) {
    }

    // "sections": [ { "roads": [ { "name": "중앙고속도로", "distance": 5120, "vertexes": [128.60, 35.87, 128.61, ...] } ] } ]
    // vertexes 는 x, y 가 번갈아 온다. summary=true 로 물으면 roads 가 없다
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Section(List<RoadPart> roads) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RoadPart(String name, int distance, List<Double> vertexes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Summary(int distance, int duration, Fare fare) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Fare(int toll) {
    }

    private final RestTemplate restTemplate;
    private final String restKey;
    // "가평", "서울 마포구" 같은 이름의 좌표는 바뀌지 않는다. 계산하기를 누를 때마다 다시 부르면 쿼터만 줄어서 기억해 둔다
    private final Map<String, Point> places = new ConcurrentHashMap<>();
    // 같은 출발·도착 길은 다시 묻지 않는다. 역할 카드를 옮길 때마다 열린 화면이 길을 다시 읽어서, 두면 하루 호출 한도를 금방 쓴다
    private final Map<String, Optional<Drive>> drives = new ConcurrentHashMap<>();
    private final Map<String, Road> roads = new ConcurrentHashMap<>();
    // 지도를 열 때마다 같은 숙소를 다시 찾지 않는다
    private final Map<String, Stay> stays = new ConcurrentHashMap<>();

    public KakaoMapClient(RestTemplate restTemplate, @Value("${tripmate.kakao.rest-key}") String restKey) {
        this.restTemplate = restTemplate;
        this.restKey = restKey;
    }

    public boolean ready() {
        return !UNSET.equals(restKey);
    }

    // 방 지역("가평")·출발 동네("서울 마포구")는 주소로 먼저 찾고, "강남역"처럼 주소가 아니면 장소 이름으로 찾는다
    // 못 찾은 것은 기억하지 않는다. 키를 막 켠 직후처럼 잠깐 실패한 것이 굳지 않게
    public Optional<Point> find(String query) {
        var key = query.strip();
        var cached = places.get(key);
        if (cached != null) return Optional.of(cached);
        for (var url : List.of(ADDRESS_URL, KEYWORD_URL)) {
            var point = get(url, Places.class, key)
                    .map(Places::documents)
                    .filter(documents -> documents != null && !documents.isEmpty())
                    .map(documents -> documents.get(0))
                    .orElse(null);
            if (point != null) {
                if (places.size() >= CACHE_SIZE) places.clear();
                places.put(key, point);
                return Optional.of(point);
            }
        }
        return Optional.empty();
    }

    // 링크가 사진을 안 줄 때(야놀자·네이버처럼 미리보기를 막는 곳) 이름으로 같은 숙소를 찾아 사진을 빌려 온다.
    // "가평 브룩5" 처럼 방 지역을 붙여 먼저 찾고, 없으면 이름만으로. 이름이 서로 안 겹치면 다른 숙소라 버린다
    // (틀린 사진은 없는 사진보다 나쁘다). 지역이 주소에 든 것을 먼저 고른다
    public Optional<Stay> findStay(String name, String region) {
        if (name == null || name.isBlank()) return Optional.empty();
        var key = name.strip() + "|" + region;
        var cached = stays.get(key);
        if (cached != null) return Optional.of(cached);
        var hasRegion = region != null && !region.isBlank() && !name.contains(region.strip());
        var queries = hasRegion ? List.of(region.strip() + " " + name.strip(), name.strip()) : List.of(name.strip());
        for (var query : queries) {
            var found = get(STAY_URL, Stays.class, query)
                    .map(Stays::documents)
                    .flatMap(stays -> pickStay(stays, name, region));
            if (found.isPresent()) {
                if (stays.size() >= CACHE_SIZE) stays.clear();
                stays.put(key, found.get());
                return found;
            }
        }
        return Optional.empty();
    }

    // "가평 독채펜션" 처럼 지역을 붙인 말로 숙박 장소를 열다섯까지(카카오가 한 번에 주는 최대)
    public List<Place> searchStays(String query) {
        return places(get(STAY_LIST_URL, PlaceList.class, query));
    }

    // 가까운 곳 다섯. code 는 카카오 장소 분류(MT1 마트, OL7 주유소, FD6 음식점)
    public List<Place> nearby(String code, Point center) {
        return places(get(NEARBY_URL, PlaceList.class, code, center.x(), center.y()));
    }

    // 한 점 둘레에서 "수목원"·"맛집" 같은 낱말로 열다섯 곳까지
    public List<Spot> searchAround(String query, Point center) {
        return get(AROUND_URL, SpotList.class, query, center.x(), center.y())
                .map(SpotList::documents).orElse(List.of());
    }

    private static List<Place> places(Optional<PlaceList> found) {
        return found.map(PlaceList::documents).orElse(List.of());
    }

    // 사람이 적은 말에 든 숙소 종류. "바비큐 되는 독채" -> 독채, 하나도 없으면 펜션
    public static String stayWord(String text) {
        var words = STAY_WORDS.matcher(text);
        return words.find() ? words.group() : "펜션";
    }

    static Optional<Stay> pickStay(List<Stay> stays, String name, String region) {
        if (stays == null) return Optional.empty();
        var wanted = simple(name, region);
        var same = stays.stream()
                .filter(stay -> stay.id() != null && stay.name() != null)
                .filter(stay -> sameName(simple(stay.name(), region), wanted))
                .toList();
        if (region != null && !region.isBlank()) {
            var inRegion = same.stream()
                    .filter(stay -> stay.address() != null && stay.address().contains(region.strip()))
                    .findFirst();
            if (inRegion.isPresent()) return inRegion;
        }
        return same.stream().findFirst();
    }

    // "브룩5" 와 "BROOK5(브룩5)" 처럼 흔한 낱말을 뺀 이름을 한쪽이 품으면 같은 숙소로 본다. 두 글자 아래는 너무 흔해서 안 본다
    private static boolean sameName(String found, String wanted) {
        var shorter = Math.min(found.length(), wanted.length());
        return shorter >= 2 && (found.contains(wanted) || wanted.contains(found));
    }

    // 지역 이름, 숙소 종류 낱말(펜션·풀빌라 따위), 띄어쓰기·괄호·기호를 빼고 소문자로.
    // "가평 BROOK5(브룩5) 풀빌라" → "brook5브룩5". 안 빼면 "펜션" 만 같아도 같은 숙소로 잘못 본다
    private static String simple(String text, String region) {
        var name = text.toLowerCase(Locale.ROOT);
        if (region != null && !region.isBlank()) name = name.replace(region.strip().toLowerCase(Locale.ROOT), "");
        return STAY_WORDS.matcher(name).replaceAll("").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    // 카카오가 "길 없음"이라고 한 것도 기억한다. 안 그러면 화면을 열 때마다 다시 물어 하루 호출 한도를 쓴다.
    // 카카오에 못 닿은 것과 지금만 막힌 길은 기억하지 않는다
    public Optional<Drive> drive(Point from, Point to) {
        var key = from.param() + ">" + to.param();
        var cached = drives.get(key);
        if (cached != null) return cached;
        var answer = get(DIRECTIONS_URL, Directions.class, from.param(), to.param());
        var found = foundRoute(answer).map(Route::summary)
                .map(s -> new Drive(s.distance(), s.duration(), s.fare() == null ? 0 : s.fare().toll()));
        var closedNow = answer.map(Directions::routes).stream().flatMap(List::stream)
                .anyMatch(route -> CLOSED_NOW.contains(route.resultCode()));
        if (answer.isPresent() && !closedNow) {
            if (drives.size() >= DRIVE_CACHE_SIZE) drives.clear();
            drives.put(key, found);
        }
        return found;
    }

    // 실제 도로를 따라가는 길
    public Optional<Road> road(Point from, Point to) {
        return readRoad(from.param() + ">" + to.param(), ROAD_URL, from.param(), to.param());
    }

    // 마트처럼 한 곳을 들렀다 가는 길. 거리와 시간은 들른 길 전체다
    public Optional<Road> roadVia(Point from, Point stop, Point to) {
        var key = from.param() + ">" + stop.param() + ">" + to.param();
        return readRoad(key, VIA_ROAD_URL, from.param(), to.param(), stop.param());
    }

    private Optional<Road> readRoad(String key, String url, Object... places) {
        var cached = roads.get(key);
        if (cached != null) return Optional.of(cached);
        var answer = get(url, Directions.class, places);
        var found = foundRoute(answer).filter(route -> route.sections() != null).map(route -> {
            var parts = route.sections().stream().flatMap(section -> section.roads().stream()).toList();
            var summary = route.summary();
            return new Road(summary.distance(), summary.duration(), mainRoadNames(parts), path(parts));
        });
        found.ifPresent(road -> {
            if (roads.size() >= CACHE_SIZE) roads.clear();
            roads.put(key, road);
        });
        return found;
    }

    // result_code 가 0 이 아니면(출발·도착이 너무 가깝거나 길이 없음) 길을 못 찾은 것이다
    private static Optional<Route> foundRoute(Optional<Directions> answer) {
        return answer.filter(d -> d.routes() != null && !d.routes().isEmpty())
                .map(d -> d.routes().get(0))
                .filter(route -> route.resultCode() == 0);
    }

    // 가장 많이 달리는 도로 셋을 지나는 차례대로. 이름 없는 길은 뺀다
    private static List<String> mainRoadNames(List<RoadPart> parts) {
        var metersByName = new LinkedHashMap<String, Integer>();
        for (var part : parts) {
            if (part.name() != null && !part.name().isBlank()) {
                metersByName.merge(part.name(), part.distance(), Integer::sum);
            }
        }
        var longest = metersByName.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(MAX_ROAD_NAMES)
                .map(Map.Entry::getKey)
                .toList();
        return metersByName.keySet().stream().filter(longest::contains).toList();
    }

    // 좌표를 고르게 솎는다. 도착점은 늘 남긴다
    private static List<Point> path(List<RoadPart> parts) {
        var points = new ArrayList<Point>();
        for (var part : parts) {
            for (int i = 0; i + 1 < part.vertexes().size(); i += 2) {
                points.add(new Point(part.vertexes().get(i), part.vertexes().get(i + 1)));
            }
        }
        int step = points.size() / MAX_PATH_POINTS + 1;
        var thinned = new ArrayList<Point>();
        for (int i = 0; i < points.size(); i += step) thinned.add(points.get(i));
        if (step > 1) thinned.add(points.get(points.size() - 1));
        return thinned;
    }

    private <T> Optional<T> get(String url, Class<T> type, Object... params) {
        if (!ready()) return Optional.empty();
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "KakaoAK " + restKey);
        try {
            var response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), type, params);
            return Optional.ofNullable(response.getBody());
        } catch (RestClientException e) {
            return Optional.empty();
        }
    }
}
