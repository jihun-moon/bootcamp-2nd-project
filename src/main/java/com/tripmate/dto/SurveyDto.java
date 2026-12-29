package com.tripmate.dto;

import com.tripmate.entity.ActivityStyle;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Chore;
import com.tripmate.entity.PlanningStyle;
import com.tripmate.entity.StayType;
import com.tripmate.entity.SurveyAnswer;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SurveyDto {

    private SurveyDto() {
    }

    // {
    //   "activity": "INDOOR", "planning": "PLANNER", "hasCar": true, "separateDeparture": false,
    //   "departure": "서울 마포구", "mobilityLimited": false, "avoid": ["DRIVING"], "want": ["PHOTO"],
    //   "stayType": "PRIVATE_HOUSE", "preferences": { "PRIVATE_BBQ": 5, "HEATED_POOL": 3 }, "wish": "새벽 별 보기"
    // }
    public record Request(@NotNull ActivityStyle activity, @NotNull PlanningStyle planning,
            boolean hasCar, boolean separateDeparture, @Size(max = 30) String departure,
            boolean mobilityLimited, Set<Chore> avoid, @Size(max = 2) Set<Chore> want,
            StayType stayType, Map<Amenity, @NotNull @Min(1) @Max(5) Integer> preferences,
            @Size(max = 60) String wish) {
    }

    // mobilityLimited·departure 가 null 이면 칸째로 빠진다. 본인·방장이 아닌 사람에게는 있는지조차 안 보이게
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Response(Long memberId, ActivityStyle activity, PlanningStyle planning,
            boolean hasCar, boolean separateDeparture, String departure, Boolean mobilityLimited,
            Set<Chore> avoid, Set<Chore> want, StayType stayType, Map<Amenity, Integer> preferences,
            String wish) {

        public static Response of(SurveyAnswer answer, boolean showPrivate) {
            return new Response(answer.getMember().getId(), answer.getActivity(), answer.getPlanning(),
                    answer.isHasCar(), answer.isSeparateDeparture(), showPrivate ? answer.getDeparture() : null,
                    showPrivate ? answer.isMobilityLimited() : null,
                    Set.copyOf(answer.getAvoid()), Set.copyOf(answer.getWant()), answer.getStayType(),
                    Map.copyOf(answer.getPreferences()), answer.getWish());
        }
    }

    // POST /api/trips/1/members/2/survey/type
    // { "name": "즉흥 모험가", "line": "계획보다 그날 기분으로 밖을 누비는 사람", "tags": ["밖 활동", "즉흥"], "ai": true }
    // ai 가 false 면 AI 없이 설문 규칙(쉬기·놀기 × 계획 정도, 9가지)으로 지은 기본 유형이다
    public record TravelType(String name, String line, List<String> tags, boolean ai) {
    }
}
