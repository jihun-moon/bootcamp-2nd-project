package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.component.KakaoMapClient.Point;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 모일까 태우러 갈까, 가는 길 마트. 1 재현(방장)·2 민지가 운전하고 재현 차에 3 도윤·5 하준·7 예린이 탄다.
// 가짜 지도에서는 곧은 거리 1도가 100분이다. 재현 집에서 가평까지 100분
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RidePlanTest {

    private static final String[] NAMES = {"재현", "민지", "도윤", "서연", "하준", "지우", "예린", "시우"};
    private static final Point GOAL = new Point(128.0, 37.0);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    KakaoMapClient map;

    @BeforeEach
    void setUp() throws Exception {
        for (var i = 0; i < NAMES.length; i++) {
            var from = i == 0 ? "\"서울 마포구\"" : i == 1 ? "\"수원시\"" : "null";
            mvc.perform(put("/api/trips/1/members/" + (i + 1) + "/survey").session(TestLogin.as(mvc, NAMES[i]))
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            { "activity": "BOTH", "planning": "OUTLINE", "hasCar": %s, "separateDeparture": false,
                              "departure": %s, "mobilityLimited": false, "avoid": [] }""".formatted(i < 2, from)))
                    .andExpect(status().isOk());
        }
        when(map.ready()).thenReturn(true);
        at("가평", GOAL);
        at("서울 마포구", new Point(127.0, 37.0));
        at("수원시", new Point(127.0, 37.5));
        when(map.drive(any(), any())).thenAnswer(call -> {
            Point from = call.getArgument(0);
            Point to = call.getArgument(1);
            var minutes = Math.hypot(from.x() - to.x(), from.y() - to.y()) * 100;
            return Optional.of(new KakaoMapClient.Drive(0, (int) Math.round(minutes * 60), 0));
        });
    }

    private void at(String place, Point point) {
        when(map.find(place)).thenReturn(Optional.of(point));
    }

    private void station(double x) {
        when(map.nearby(eq("SW8"), any()))
                .thenReturn(List.of(new KakaoMapClient.Place("1", "가운데역", "서울", x, 37.0, 100)));
    }

    private ResultActions from(String who, long memberId, String place) throws Exception {
        return mvc.perform(put("/api/trips/1/cars/rides/" + memberId + "/from").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"place\": \"" + place + "\" }"));
    }

    private ResultActions read(String who, String path) throws Exception {
        return mvc.perform(get("/api/trips/1/cars" + path).session(TestLogin.as(mvc, who)));
    }

    @Test
    void 가는_길에_사는_사람은_태우러_가는_게_빠르다() throws Exception {
        at("하남시", new Point(127.5, 37.0));
        at("남양주시", new Point(127.7, 37.0));
        station(127.1);
        from("도윤", 3, "남양주시").andExpect(status().isOk());
        from("하준", 5, "하남시").andExpect(status().isOk());

        // 50분 뒤 하준, 5분 태우고 20분 뒤 도윤, 5분 태우고 30분
        read("재현", "/1/plan").andExpect(status().isOk())
                .andExpect(jsonPath("$.pickup.minutes").value(110))
                .andExpect(jsonPath("$.pickup.stops[*].memberId", contains(5, 3)))
                .andExpect(jsonPath("$.pickup.stops[*].afterMinutes", contains(50, 75)))
                // 도윤이 역까지 차로 60분 거리라 90분으로 어림하고, 역에서 90분
                .andExpect(jsonPath("$.gather.place").value("가운데역"))
                .andExpect(jsonPath("$.gather.minutes").value(180))
                .andExpect(jsonPath("$.missingIds", contains(7)))
                .andExpect(content().string(not(containsString("하남"))));
    }

    @Test
    void 반대쪽에_사는_사람은_모이는_게_빠르고_다른_차가_가까우면_알려_준다() throws Exception {
        at("화성시", new Point(127.0, 37.5));
        station(127.3);
        from("도윤", 3, "화성시");
        read("재현", "/1/plan")
                .andExpect(jsonPath("$.gather.minutes").value(157))
                .andExpect(jsonPath("$.pickup.minutes").value(167))
                .andExpect(jsonPath("$.betterCars[0].memberId").value(3))
                .andExpect(jsonPath("$.betterCars[0].driverId").value(2))
                .andExpect(jsonPath("$.betterCars[0].savedMinutes").value(62));
    }

    @Test
    void 출발_동네는_본인과_방장만_보고_견준_결과는_운전자와_방장만() throws Exception {
        from("도윤", 3, "하남시").andExpect(jsonPath("$.noPlaceIds", contains(4, 5, 6, 7, 8)))
                .andExpect(content().string(not(containsString("하남"))));
        read("도윤", "/rides/3/from").andExpect(jsonPath("$.place").value("하남시"));
        read("재현", "/rides/3/from").andExpect(jsonPath("$.place").value("하남시"));
        read("서연", "/rides/3/from").andExpect(status().isForbidden());
        from("서연", 3, "부산").andExpect(status().isForbidden());
        read("도윤", "/1/plan").andExpect(status().isForbidden());
        read("민지", "/2/plan").andExpect(status().isOk());
    }

    @Test
    void 아무도_동네를_안_적었으면_누구_것이_필요한지만_알려_준다() throws Exception {
        read("재현", "/1/plan").andExpect(status().isOk())
                .andExpect(jsonPath("$.gather").doesNotExist())
                .andExpect(jsonPath("$.missingIds", contains(3, 5, 7)))
                .andExpect(jsonPath("$.betterCars", empty()));
    }

    @Test
    void 마트는_가는_길에_덜_돌아가는_순이다() throws Exception {
        // 장보기 맡은 사람이 어느 차에 타든 같은 곳에서 떠나게
        at("수원시", new Point(127.0, 37.0));
        var onWay = new Point(127.6, 37.0);
        when(map.road(any(), any())).thenReturn(Optional.of(new KakaoMapClient.Road(0, 0, List.of(), List.of(onWay))));
        when(map.nearby("MT1", GOAL))
                .thenReturn(List.of(new KakaoMapClient.Place("1", "숙소 뒤 마트", "가평", 128.1, 37.0, 9000)));
        when(map.nearby("MT1", onWay))
                .thenReturn(List.of(new KakaoMapClient.Place("2", "길가 마트", "남양주", 127.6, 37.0, 10)));

        read("도윤", "/marts").andExpect(jsonPath("$.goal").value("가평"))
                .andExpect(jsonPath("$.marts[*].name", contains("길가 마트", "숙소 뒤 마트")))
                .andExpect(jsonPath("$.marts[*].moreMinutes", contains(0, 20)))
                .andExpect(jsonPath("$.marts[0].meters").doesNotExist())
                .andExpect(content().string(not(containsString("마포"))));
    }
}
