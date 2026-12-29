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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 가는 길에 들를 마트. 예시 방(id 1) 가평. 가짜 지도에서는 곧은 거리 1도가 100분이다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MartTest {

    private static final Point HOME = new Point(127.0, 37.0);
    private static final Point ON_WAY = new Point(127.6, 37.0);
    private static final Point GOAL = new Point(128.0, 37.0);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    KakaoMapClient map;

    @BeforeEach
    void setUp() {
        when(map.ready()).thenReturn(true);
        when(map.find("가평")).thenReturn(Optional.of(GOAL));
        when(map.find("서울 마포구")).thenReturn(Optional.of(HOME));
        when(map.nearby("MT1", GOAL))
                .thenReturn(List.of(new KakaoMapClient.Place("1", "숙소 뒤 마트", "가평", 128.1, 37.0, 9000)));
        when(map.nearby("MT1", ON_WAY))
                .thenReturn(List.of(new KakaoMapClient.Place("2", "길가 마트", "남양주", 127.6, 37.0, 10)));
        when(map.road(any(), any()))
                .thenReturn(Optional.of(new KakaoMapClient.Road(0, 0, List.of(), List.of(ON_WAY))));
        when(map.drive(any(), any())).thenAnswer(call -> {
            Point from = call.getArgument(0);
            Point to = call.getArgument(1);
            var minutes = Math.hypot(from.x() - to.x(), from.y() - to.y()) * 100;
            return Optional.of(new KakaoMapClient.Drive(0, (int) Math.round(minutes * 60), 0));
        });
    }

    private ResultActions marts(String who) throws Exception {
        return mvc.perform(get("/api/trips/1/cars/marts").session(TestLogin.as(mvc, who)));
    }

    // 예시 방은 재현과 민지가 운전한다. 장보기 맡은 사람이 어느 차에 타든 같은 곳에서 떠나게 둘 다 적는다
    private void drivesFrom(String name, int memberId, String departure) throws Exception {
        mvc.perform(put("/api/trips/1/members/" + memberId + "/survey").session(TestLogin.as(mvc, name))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": true, "separateDeparture": false,
                          "departure": "%s", "mobilityLimited": false }""".formatted(departure)))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void 가는_길에_덜_돌아가는_순이고_출발_동네는_안_내보낸다() throws Exception {
        drivesFrom("재현", 1, "서울 마포구");
        drivesFrom("민지", 2, "서울 마포구");

        marts("도윤").andExpect(jsonPath("$.goal").value("가평"))
                .andExpect(jsonPath("$.marts[*].name", contains("길가 마트", "숙소 뒤 마트")))
                .andExpect(jsonPath("$.marts[*].moreMinutes", contains(0, 20)))
                .andExpect(jsonPath("$.marts[0].meters").doesNotExist())
                .andExpect(content().string(not(containsString("마포"))));
    }

    @Test
    void 떠나는_곳을_모르면_숙소에서_가까운_순이다() throws Exception {
        marts("도윤").andExpect(jsonPath("$.marts[*].name", contains("숙소 뒤 마트")))
                .andExpect(jsonPath("$.marts[0].meters").value(9000))
                .andExpect(jsonPath("$.marts[0].moreMinutes").doesNotExist());
    }

    @Test
    void 지도가_꺼져_있으면_빈_목록이고_방_사람만_본다() throws Exception {
        when(map.ready()).thenReturn(false);
        marts("도윤").andExpect(status().isOk()).andExpect(jsonPath("$.marts", empty()));
        marts("남").andExpect(status().isNotFound());
    }
}
