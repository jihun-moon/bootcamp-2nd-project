package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import com.tripmate.entity.Trip;
import com.tripmate.repository.TripRepository;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 같은 멤버로 다음 여행. 예시 방(id 1) 8명, 방장 재현
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NextTripTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private long nextOf(String who, int status) throws Exception {
        var body = mvc.perform(post("/api/trips/1/next").session(TestLogin.as(mvc, who)))
                .andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).path("tripId").asLong();
    }

    // 2탄은 다녀온 뒤에만 열린다. 예시 방을 끝난 여행으로 바꿔 둔다
    @BeforeEach
    void 다녀온_여행으로() {
        var today = LocalDate.now();
        tripRepository.findById(1L).orElseThrow().updatePeriod(today.minusDays(5), today.minusDays(3));
    }

    @Test
    void 누른_사람이_아니라_지난_방장이_방장이고_8명이_그대로_들어간다() throws Exception {
        mvc.perform(put("/api/trips/1/rules").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"driverPaysFuel\": false, \"refundNoShow\": true, \"drinksSeparate\": true }"));

        var id = nextOf("민지", 201);

        mvc.perform(get("/api/trips/" + id).session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.members.length()").value(8))
                .andExpect(jsonPath("$.members[0].name").value("재현"))
                .andExpect(jsonPath("$.members[0].host").value(true))
                .andExpect(jsonPath("$.members[1].host").value(false))
                .andExpect(jsonPath("$.members[0].surveyDone").value(false))
                .andExpect(jsonPath("$.title").value("겨울 펜션 2박 3일 2탄"))
                .andExpect(jsonPath("$.startDate").doesNotExist())
                .andExpect(jsonPath("$.rules.driverPaysFuel").value(false))
                .andExpect(jsonPath("$.rules.refundNoShow").value(true));

        // 다른 사람 첫 화면 "내 여행방"에도 바로 보인다
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "시우")))
                .andExpect(jsonPath("$[0].id").value(id));
        // 역할 칸도 같이 생긴다
        mvc.perform(get("/api/trips/" + id + "/roles").session(TestLogin.as(mvc, "시우")))
                .andExpect(status().isOk());
    }

    @Test
    void 다음_방에서는_지난번_내_설문이_채워지고_남의_것은_못_본다() throws Exception {
        var minjiInFirst = meIdIn(1L, "민지");
        mvc.perform(put("/api/trips/1/members/" + minjiInFirst + "/survey").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"activity\": \"OUTDOOR\", \"planning\": \"OUTLINE\", \"hasCar\": true,"
                                + " \"departure\": \"수원시 팔달구\", \"separateDeparture\": false,"
                                + " \"mobilityLimited\": false, \"avoid\": [], \"preferences\": { \"DETACHED\": 5 } }"))
                .andExpect(status().isOk());
        var id = nextOf("재현", 201);
        var last = "/api/trips/" + id + "/members/" + meIdIn(id, "민지") + "/survey/last";

        mvc.perform(get(last).session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activity").value("OUTDOOR"))
                .andExpect(jsonPath("$.departure").value("수원시 팔달구"));
        mvc.perform(get(last).session(TestLogin.as(mvc, "재현"))).andExpect(status().isForbidden());
        // 지난 방이 없는 첫 방은 채울 답이 없다
        mvc.perform(get("/api/trips/1/members/" + minjiInFirst + "/survey/last").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isNoContent());
    }

    private long meIdIn(long tripId, String who) throws Exception {
        var body = mvc.perform(get("/api/trips/" + tripId).session(TestLogin.as(mvc, who)))
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("meId").asLong();
    }

    @Test
    void 두_번째로_누르면_새로_안_만들고_그_방으로_간다() throws Exception {
        var first = nextOf("재현", 201);
        var second = nextOf("도윤", 200);
        assertThat(second).isEqualTo(first);

        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "예린")))
                .andExpect(jsonPath("$.nextTripId").value(first));
    }

    @Test
    void 혼자_다녀온_방의_다음_방도_혼자_쓰는_방이다() throws Exception {
        var api = new TestApi(mvc);
        var alone = TestLogin.as(mvc, "혼자");
        var newTrip = "{ \"title\": \"나 홀로 경주\", \"destination\": \"경주\" }";
        var id = api.call(post("/api/trips").session(alone), newTrip, 201).get("id").asLong();
        api.call(put("/api/trips/" + id + "/solo").session(alone), "{ \"on\": true }", 200);
        var today = LocalDate.now();
        tripRepository.findById(id).orElseThrow().updatePeriod(today.minusDays(3), today.minusDays(2));

        var next = api.call(post("/api/trips/" + id + "/next").session(alone), null, 201).get("tripId").asLong();
        var room = api.call(get("/api/trips/" + next).session(alone), null, 200);
        assertThat(room.get("solo").asBoolean()).isTrue();
    }

    @Test
    void 새_방에서_빠진_사람은_지난_방_단추로_다시_못_들어온다() throws Exception {
        var next = nextOf("재현", 201);
        var minjiInNext = meIdIn(next, "민지");
        mvc.perform(delete("/api/trips/" + next + "/members/" + minjiInNext).session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isNoContent());
        nextOf("민지", 403);
        mvc.perform(get("/api/trips/" + next).session(TestLogin.as(mvc, "민지"))).andExpect(status().isNotFound());
    }

    @Test
    void 방에_없는_사람은_못_만든다() throws Exception {
        mvc.perform(post("/api/trips/1/next").session(TestLogin.as(mvc, "모르는사람")))
                .andExpect(status().isNotFound());
    }

    @Test
    void 이름은_2탄_3탄으로_이어진다() {
        assertThat(Trip.sequelOf("가평 2박 3일")).isEqualTo("가평 2박 3일 2탄");
        assertThat(Trip.sequelOf("가평 2박 3일 2탄")).isEqualTo("가평 2박 3일 3탄");
        assertThat(Trip.sequelOf("MT 9탄")).isEqualTo("MT 10탄");
        // 숫자가 너무 크면 몇 탄인지 세지 않고 새로 붙인다
        assertThat(Trip.sequelOf("MT 99999999999탄")).isEqualTo("MT 99999999999탄 2탄");
        assertThat(Trip.sequelOf("가".repeat(100))).hasSize(100);
    }

    @Test
    void 다녀오기_전에는_2탄을_못_연다() throws Exception {
        var today = LocalDate.now();
        tripRepository.findById(1L).orElseThrow().updatePeriod(today.plusDays(3), today.plusDays(5));
        nextOf("민지", 400);
    }

    @Test
    void 이어_연_방에서_바로_또_열어_방을_찍어_내지_못한다() throws Exception {
        var second = nextOf("민지", 201);
        // 2탄은 날짜가 비어 있어 아직 다녀오지 않은 방이다
        mvc.perform(post("/api/trips/" + second + "/next").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isBadRequest());
    }
}
