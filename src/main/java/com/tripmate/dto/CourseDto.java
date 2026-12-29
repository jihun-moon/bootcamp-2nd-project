package com.tripmate.dto;

import com.tripmate.entity.CourseStop;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class CourseDto {

    // 이보다 긴 여행은 앞의 닷새만 짠다
    public static final int MAX_DAYS = 5;
    private static final String PLACE_PAGE = "https://place\\.map\\.kakao\\.com/\\d+";

    private CourseDto() {
    }

    // -> { "base": "숲속 독채", "slots": [ { "day": 1, "kind": "PLAY", "label": "구경", "options": [...] } ] }
    // options 의 첫째가 추천이고 나머지는 "다른 곳"을 누를 때 차례로 보인다. 칸끼리 겹치는 곳은 없다
    public record Recommendation(String base, List<Slot> slots) {
    }

    public record Slot(int day, CourseStop.Kind kind, String label, List<Option> options) {
    }

    public record Option(String name, String address, String url, double x, double y, String why) {
    }

    // PUT /api/trips/1/course  { "stops": [ { "day": 1, "kind": "PLAY", "name": "수목원", ... } ] }   빈 목록이면 코스를 지운다
    public record SaveRequest(@NotNull @Size(max = 20) List<@NotNull @Valid Stop> stops) {
    }

    public record Stop(@Min(1) @Max(MAX_DAYS) int day, @NotNull CourseStop.Kind kind,
            @NotBlank @Size(max = 100) String name, @Size(max = 200) String address,
            @NotNull @Size(max = 100) @Pattern(regexp = PLACE_PAGE) String url, double x, double y) {
    }

    public record StopView(int day, CourseStop.Kind kind, String label, String name, String address, String url,
            double x, double y) {

        public static StopView of(CourseStop stop) {
            return new StopView(stop.getDayNo(), stop.getKind(), stop.getKind().getLabel(), stop.getName(),
                    stop.getAddress(), stop.getUrl(), stop.getX(), stop.getY());
        }
    }
}
