package com.tripmate.dto;

import com.tripmate.component.KakaoMapClient;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Stay;
import com.tripmate.entity.StayType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class StayDto {

    public static final int MAX_MEMO = 200;

    private StayDto() {
    }

    // url 에는 앱 공유 글을 통째로 넣어도 된다(ShareText 가 링크와 이름을 뽑는다). 그래서 링크가 들어 있기만 보면 된다
    private static final String SHARED = "(?s).*https?://\\S+.*";

    // { "url": "https://example.com/stay/1", "title": "숲속 독채", "price": 240000, "basePeople": 4,
    //   "extraPrice": 20000, "amenities": ["DETACHED", "PRIVATE_BBQ"] }
    // title 을 비우면 링크의 og:title, 그것도 없으면 공유 글의 이름을 쓴다. 올린 사람은 로그인한 본인
    public record CreateRequest(@NotBlank @Size(max = Stay.MAX_URL) @Pattern(regexp = SHARED) String url,
            @Size(max = 200) String title,
            @PositiveOrZero @Max(100_000_000) Integer price,
            @Min(1) @Max(50) Integer basePeople,
            @PositiveOrZero @Max(1_000_000) Integer extraPrice,
            Set<Amenity> amenities) {
    }

    // POST /api/trips/1/stays/preview  { "url": "https://...", "title": "브룩5" }
    // title 은 사람이 적은 숙소 이름(없어도 된다). 링크가 사진을 안 주면 이 이름으로 카카오맵에서 찾는다
    public record PreviewRequest(@NotBlank @Size(max = Stay.MAX_URL) @Pattern(regexp = SHARED) String url,
            @Size(max = 200) String title) {
    }

    // -> { "title": "가평 숲속 독채", "imageUrl": "https://...", "price": 238000,
    //      "amenities": ["DETACHED", "PRIVATE_BBQ"], "photoFromMap": false, "aiFilled": false }
    // price 는 링크가 알려 준 1박 가격(원). 날짜마다 달라 "링크 기준"으로만 보인다. imageUrl 은 https 만(아니면 null).
    // photoFromMap 은 사진을 링크가 아니라 카카오맵의 같은 이름 숙소에서 가져왔다는 뜻(화면이 "다르면 알려 달라"고 쓴다)
    // aiFilled 는 낱말로 못 찾은 1박 값·조건을 AI 가 소개 글을 읽고 채웠다는 뜻(화면이 "맞는지 봐 달라"고 쓴다)
    public record Preview(String title, String imageUrl, Integer price, Set<Amenity> amenities, boolean photoFromMap,
            boolean aiFilled) {
    }

    // POST /api/trips/1/stays/search  { "wish": "바베큐 되는 조용한 독채" }
    public record SearchRequest(@NotBlank @Size(max = 100) String wish) {
    }

    // -> { "words": ["독채펜션", "풀빌라"], "places": [ { "name": "숲속 독채", "address": "경기 가평군 ...",
    //      "url": "https://place.map.kakao.com/8", "x": 127.51, "y": 37.83, "minutes": 70, "meters": null } ] }
    // minutes 는 차를 가져가는 사람들의 편도 평균. 못 세면 null
    public record SearchResult(List<String> words, List<PlaceView> places) {
    }

    // POST /api/trips/1/stays/recommend  { "type": "POOL_VILLA", "seen": ["https://place.map.kakao.com/1"] }
    // type 은 그 종류만 볼 때(비우면 설문대로), seen 은 이미 본 곳
    public record RecommendRequest(StayType type,
            @Size(max = 100) List<@NotBlank @Size(max = 200) String> seen) {
    }

    // -> { "picks": [ { "place": { "name": "숲속 독채", ... }, "type": "독채", "likes": 5 } ], "more": true }
    // 그 종류가 끌린다고 한 사람이 likes 명. 아무도 종류를 안 골랐으면 type 은 null, likes 는 0
    public record Recommendation(List<Pick> picks, boolean more) {
    }

    public record Pick(PlaceView place, String type, long likes) {
    }

    // GET /api/trips/1/stays/map
    // -> [ { "id": 3, "label": "숲속 독채", "x": 127.51, "y": 37.83, "minutes": 70 } ]   minutes 는 위와 같은 편도 평균
    public record MapSpot(Long id, String label, double x, double y, Integer minutes) {
    }

    // GET /api/trips/1/stays/nearby?kind=MART
    // -> { "center": { "label": "숲속 독채", "x": 127.5, "y": 37.8 }, "places": [{ "name": "하나로마트", ... }] }
    public record Nearby(CarDto.Spot center, List<PlaceView> places) {
    }

    public enum NearbyKind {
        MART("MT1"), FOOD("FD6"), CAFE("CE7"), STORE("CS2"), GAS("OL7");

        private final String code;

        NearbyKind(String code) {
            this.code = code;
        }

        public String getCode() { return code; }
    }

    public record PlaceView(String name, String address, String url, double x, double y, Integer minutes,
            Integer meters) {

        public static PlaceView of(KakaoMapClient.Place place, Integer minutes) {
            return new PlaceView(place.name(), place.address(), place.pageUrl(), place.x(), place.y(), minutes,
                    place.distance());
        }
    }

    // { "amenities": ["DETACHED", "HEATED_POOL"] } 또는 { "fee": { "price": 240000, ... } }   보낸 것만 고친다
    public record UpdateRequest(Set<Amenity> amenities, @Valid Fee fee) {
    }

    // 요금 세 칸은 한 번에 고친다. 비운 칸은 "모름"이 된다
    public record Fee(@PositiveOrZero @Max(100_000_000) Integer price,
            @Min(1) @Max(50) Integer basePeople,
            @PositiveOrZero @Max(1_000_000) Integer extraPrice) {
    }

    // { "memo": "체크인 3시, 문 비밀번호는 전날 문자로" }   append 가 true 면 지금 메모 뒤에 한 줄 붙인다
    public record MemoRequest(@Size(max = MAX_MEMO) String memo, Boolean append) {
    }

    // { "stayId": 3 }   stayId null = 표 취소
    public record VoteRequest(Long stayId) {
    }

    // { "stayId": 3 }   stayId null = 마감 풀기(방장만)
    public record ChooseRequest(Long stayId) {
    }

    // amenities 는 칸 순서와 한글 이름. 화면(stays.js)이 이름을 따로 들고 있지 않게 여기서 준다
    // stayTypes 는 끌린다고 한 사람이 있는 숙소 종류만, 많은 것부터("아무 데나"는 뺀다)
    public record Board(List<AmenityView> amenities, List<StayTypeView> stayTypes,
            Map<Amenity, Preference> preferences, int surveyed, List<StayView> stays) {

        // 문 비밀번호가 적혀 있을 수 있어 AI 에게 줄 때는 메모를 뺀다
        public Board withoutMemo() {
            return new Board(amenities, stayTypes, preferences, surveyed,
                    stays.stream().map(StayView::withoutMemo).toList());
        }
    }

    public record AmenityView(Amenity key, String label) {
    }

    public record StayTypeView(StayType key, String label, long count) {
    }

    // 평균만 보면 4:4 로 갈린 조건이 무난해 보여서 가장 낮게 준 점수를 같이 준다. mustCount 는 "꼭"이라고 한 사람 수
    public record Preference(double avg, int min, long mustCount) {
    }

    public record StayView(Long id, Long addedById, String title, String url, String imageUrl, Integer price,
            Integer basePeople, Integer extraPrice, boolean chosen, Set<Amenity> amenities, List<Long> voterIds,
            String memo) {

        public static StayView of(Stay stay, List<Long> voterIds) {
            var addedById = (stay.getAddedBy() == null) ? null : stay.getAddedBy().getId();
            return new StayView(stay.getId(), addedById, stay.getTitle(), stay.getUrl(), stay.getImageUrl(),
                    stay.getPrice(), stay.getBasePeople(), stay.getExtraPrice(), stay.isChosen(),
                    Set.copyOf(stay.getAmenities()), voterIds, stay.getMemo());
        }

        StayView withoutMemo() {
            return new StayView(id, addedById, title, url, imageUrl, price, basePeople, extraPrice, chosen, amenities,
                    voterIds, null);
        }
    }
}
