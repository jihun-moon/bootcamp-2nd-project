package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1). 1 재현(방장), 2 민지, 3 도윤, 4 서연
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NudgeControllerTest {

    @Autowired
    MockMvc mvc;

    MockHttpSession minji;
    MockHttpSession doyun;

    @BeforeEach
    void setUp() throws Exception {
        minji = TestLogin.as(mvc, "민지");
        doyun = TestLogin.as(mvc, "도윤");
    }

    private ResultActions nudge(MockHttpSession who, String body) throws Exception {
        return mvc.perform(post("/api/trips/1/nudges").session(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions mine(MockHttpSession who) throws Exception {
        return mvc.perform(get("/api/trips/1/nudges").session(who));
    }

    @Test
    void 콕_찌르면_찔린_사람_화면에_바로_뜬다() throws Exception {
        nudge(minji, "{ \"memberIds\": [3, 4], \"kind\": \"VOTE\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(2))
                .andExpect(jsonPath("$.skipped").value(0));

        mine(doyun).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].fromName").value("민지"))
                .andExpect(jsonPath("$[0].label").value("숙소 한 표"))
                .andExpect(jsonPath("$[0].path").value("/stays"));
        mine(minji).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void 소식은_다시_보내도_되지만_한_사람이_한_시간에_60번까지다() throws Exception {
        var trip = JsonMapper.builder().build().readTree(mvc.perform(get("/api/trips/1").session(minji))
                .andReturn().getResponse().getContentAsString());
        var noisy = new TestApi(mvc).join("시끄러운 사람", trip).session();
        var news = "{ \"memberIds\": [3], \"kind\": \"STAY_SET\" }";
        for (int i = 0; i < 60; i++) nudge(noisy, news).andExpect(status().isOk());

        nudge(noisy, news).andExpect(status().isTooManyRequests());
        nudge(minji, news).andExpect(status().isOk());
    }

    @Test
    void 콕_한도는_방을_여럿_만들어도_한_사람_것이다() throws Exception {
        var api = new TestApi(mvc);
        var noisy = TestLogin.as(mvc, "방 많은 사람");
        for (int i = 0; i < 2; i++) {
            var trip = api.call(post("/api/trips").session(noisy), "{ \"title\": \"방 " + i + "\" }", 201);
            var friend = api.join("친구 " + i, trip);
            var news = "{ \"memberIds\": [" + friend.memberId() + "], \"kind\": \"STAY_SET\" }";
            var url = "/api/trips/" + trip.get("id").asLong() + "/nudges";
            for (int j = 0; j < 30; j++) api.call(post(url).session(noisy), news, 200);
            if (i == 1) api.call(post(url).session(noisy), news, 429);
        }
    }

    @Test
    void 같은_사람을_같은_일로_한_시간_안에_다시_찌르면_쌓이지_않는다() throws Exception {
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"SURVEY\" }").andExpect(jsonPath("$.sent").value(1));
        nudge(TestLogin.as(mvc, "서연"), "{ \"memberIds\": [3], \"kind\": \"SURVEY\" }")
                .andExpect(jsonPath("$.sent").value(0))
                .andExpect(jsonPath("$.skipped").value(1));
        // 다른 일은 따로 찌를 수 있다
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"DATES\" }").andExpect(jsonPath("$.sent").value(1));

        mine(doyun).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void 나와_다른_방_사람은_찌르지_않는다() throws Exception {
        nudge(minji, "{ \"memberIds\": [2, 999], \"kind\": \"VOTE\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(0));
    }

    @Test
    void 전날_알림과_운전자_알림은_할_일이_아니라_소식으로_뜬다() throws Exception {
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"TRIP_SOON\" }").andExpect(jsonPath("$.sent").value(1));
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"CAR_LEFT\" }").andExpect(jsonPath("$.sent").value(1));
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"CAR_NEAR\" }").andExpect(jsonPath("$.sent").value(1));

        mine(doyun).andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[?(@.news == false)]", hasSize(0)));
    }

    // 전에는 표를 던진 뒤에도 "숙소 한 표 남았어요"가 사흘 동안 남아 있었다
    @Test
    void 할_일을_끝내면_그_일로_받은_콕만_사라진다() throws Exception {
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"DATES\" }");
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"SHOPPING\" }");
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"VOTE\" }");

        mvc.perform(put("/api/trips/1/shopping/items/PORK_BELLY").session(doyun)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": 30000 }")).andExpect(status().isOk());

        mine(doyun).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.kind == 'SHOPPING')]", hasSize(0)));
    }

    @Test
    void 받은_사람이_모두_받았어요를_누르면_보낸_사람들의_콕이_사라진다() throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"amount\": 80000 }")).andExpect(status().isCreated());
        nudge(minji, "{ \"memberIds\": [3, 4], \"kind\": \"SETTLE\" }").andExpect(jsonPath("$.sent").value(2));

        mvc.perform(post("/api/trips/1/payments/all").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"sending\": false, \"total\": 70000 }")).andExpect(status().isCreated());

        mine(doyun).andExpect(jsonPath("$", hasSize(0)));
        mine(TestLogin.as(mvc, "서연")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void 정해진_할_일이_아니면_400() throws Exception {
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"HELLO\" }").andExpect(status().isBadRequest());
        nudge(minji, "{ \"memberIds\": [], \"kind\": \"VOTE\" }").andExpect(status().isBadRequest());
    }

    @Test
    void 닫으면_같은_일로_받은_콕이_다_사라지고_남의_콕은_못_닫는다() throws Exception {
        nudge(minji, "{ \"memberIds\": [3], \"kind\": \"VOTE\" }");
        nudge(TestLogin.as(mvc, "서연"), "{ \"memberIds\": [3], \"kind\": \"SHOPPING\" }");
        var json = mine(doyun).andReturn().getResponse().getContentAsString();
        var nudges = JsonMapper.builder().build().readTree(json);
        var voteId = nudges.get(1).get("id").asLong();

        mvc.perform(delete("/api/trips/1/nudges/" + voteId).session(minji)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/trips/1/nudges/" + voteId).session(doyun)).andExpect(status().isNoContent());

        mine(doyun).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].kind").value("SHOPPING"));
    }

    @Test
    void 방을_나가면_받은_콕도_지운다() throws Exception {
        nudge(doyun, "{ \"memberIds\": [2], \"kind\": \"VOTE\" }").andExpect(jsonPath("$.sent").value(1));
        mvc.perform(delete("/api/trips/1/members/2").session(minji)).andExpect(status().isNoContent());

        nudge(doyun, "{ \"memberIds\": [2], \"kind\": \"SURVEY\" }").andExpect(jsonPath("$.sent").value(0));
    }
}
