package com.tripmate.dto;

import com.tripmate.entity.Amenity;
import com.tripmate.entity.Stay;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class StayDto {

    private StayDto() {
    }

    // url 에는 앱 공유 글을 통째로 넣어도 된다(ShareText 가 링크와 이름을 뽑는다). 그래서 링크가 들어 있기만 보면 된다
    private static final String SHARED = "(?s).*https?://\\S+.*";

    // { "url": "https://example.com/stay/1", "title": "숲속 독채", "amenities": ["DETACHED", "PRIVATE_BBQ"] }
    // title 을 비우면 링크의 og:title, 그것도 없으면 공유 글의 이름을 쓴다. 올린 사람은 로그인한 본인
    public record CreateRequest(@NotBlank @Size(max = Stay.MAX_URL) @Pattern(regexp = SHARED) String url,
            @Size(max = 200) String title,
            @PositiveOrZero @Max(100_000_000) Integer price,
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

    // { "amenities": ["DETACHED", "HEATED_POOL"] }
    public record UpdateRequest(Set<Amenity> amenities) {
    }

    // { "stayId": 3 }   stayId null = 표 취소
    public record VoteRequest(Long stayId) {
    }

    // { "stayId": 3 }   stayId null = 마감 풀기(방장만)
    public record ChooseRequest(Long stayId) {
    }

    // amenities 는 칸 순서와 한글 이름. 화면(stays.js)이 이름을 따로 들고 있지 않게 여기서 준다
    public record Board(List<AmenityView> amenities, Map<Amenity, Preference> preferences, int surveyed,
            List<StayView> stays) {
    }

    public record AmenityView(Amenity key, String label) {
    }

    // 평균만 보면 4:4 로 갈린 조건이 무난해 보여서 가장 낮게 준 점수를 같이 준다. mustCount 는 "꼭"이라고 한 사람 수
    public record Preference(double avg, int min, long mustCount) {
    }

    public record StayView(Long id, Long addedById, String title, String url, String imageUrl, Integer price,
            boolean chosen, Set<Amenity> amenities, List<Long> voterIds) {

        public static StayView of(Stay stay, List<Long> voterIds) {
            var addedById = (stay.getAddedBy() == null) ? null : stay.getAddedBy().getId();
            return new StayView(stay.getId(), addedById, stay.getTitle(), stay.getUrl(), stay.getImageUrl(),
                    stay.getPrice(), stay.isChosen(), Set.copyOf(stay.getAmenities()), voterIds);
        }
    }
}
