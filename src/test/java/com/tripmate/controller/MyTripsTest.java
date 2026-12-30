package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 첫 화면 "내 여행방"과 초대 링크 미리보기(og)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MyTripsTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Test
    void 참여한_방이_인원과_방장_여부와_같이_나온다() throws Exception {
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("겨울 펜션 2박 3일"))
                .andExpect(jsonPath("$[0].memberCount").value(8))
                .andExpect(jsonPath("$[0].host").value(true));
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$[0].host").value(false))
                .andExpect(jsonPath("$[0].memberId").value(2)); // 내 여행방에서 바로 나갈 때 쓴다
    }

    @Test
    void 로그인하면_방마다_내가_안_한_일이_보인다() throws Exception {
        // 예시 방은 날짜가 있어서 설문만 남는다
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$[0].todo[0]").value("survey"));
        mvc.perform(put("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "민지"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                          "departure": null, "mobilityLimited": false, "avoid": [] }"""));
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$[0].todo.length()").value(0));

        // 날짜 없는 방을 혼자 만들면 초대 → 설문, 설문을 하고 되는 날을 안 눌렀으면 날짜
        var solo = TestLogin.as(mvc, "혼자");
        var trip = mvc.perform(post("/api/trips").session(solo).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"title\": \"속초 여행\" }")).andReturn().getResponse().getContentAsString();
        var node = tools.jackson.databind.json.JsonMapper.builder().build().readTree(trip);
        mvc.perform(get("/api/me/trips").session(solo))
                .andExpect(jsonPath("$[0].todo[0]").value("invite"))
                .andExpect(jsonPath("$[0].todo[1]").value("survey"));
        var surveyUrl = "/api/trips/" + node.get("id").asLong() + "/members/" + node.get("meId").asLong() + "/survey";
        mvc.perform(put(surveyUrl).session(solo)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                          "departure": null, "mobilityLimited": false, "avoid": [] }"""));
        mvc.perform(get("/api/me/trips").session(solo))
                .andExpect(jsonPath("$[0].todo[0]").value("invite"))
                .andExpect(jsonPath("$[0].todo[1]").value("dates"));
    }

    @Test
    void 다녀온_방에는_할_일이_안_남는다() throws Exception {
        tripRepository.findById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$[0].todo.length()").value(0));
    }

    @Test
    void 로그인_안_했으면_401() throws Exception {
        mvc.perform(get("/api/me/trips")).andExpect(status().isUnauthorized());
    }

    @Test
    void 초대_링크_미리보기에_방_이름이_들어간다() throws Exception {
        var trips = mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "재현")))
                .andReturn().getResponse().getContentAsString();
        var code = tools.jackson.databind.json.JsonMapper.builder().build().readTree(trips).get("inviteCode").asText();

        mvc.perform(get("/join/" + code))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("og:title\" content=\"&#39;겨울 펜션 2박 3일&#39; 여행에 초대받았어요")))
                .andExpect(content().string(containsString("지금 8명 들어와 있어요")))
                // 가평 방이라 미리보기 그림도, 열었을 때 맨 위 사진도 가평
                .andExpect(content().string(containsString("/img/share/invite-gapyeong.jpg")))
                .andExpect(content().string(containsString("/img/region/gapyeong")))
                .andExpect(content().string(containsString("data-invite-found=\"true\"")));
    }

    @Test
    void 방_이름에_적은_링크는_초대_카드와_정산_카드에_안_실린다() throws Exception {
        var api = new TestApi(mvc);
        var jaehyun = TestLogin.as(mvc, "재현");
        var room = "{ \"title\": \"환급금 신청 https://kt-refund.example/a\", \"destination\": \"가평\" }";
        var trip = api.call(put("/api/trips/1").session(jaehyun), room, 200);
        var link = api.call(put("/api/trips/1/settlement/link").session(jaehyun), null, 200);

        for (var url : List.of("/join/" + trip.get("inviteCode").asString(), "/s/" + link.get("code").asString())) {
            var page = mvc.perform(get(url)).andReturn().getResponse().getContentAsString();
            assertThat(page.lines().filter(line -> line.contains("og:title")).findFirst().orElseThrow())
                    .contains("환급금 신청 (링크는 방에서)").doesNotContain("kt-refund");
        }
    }

    @Test
    void 혼자_가는_여행이면_친구_부르기와_설문을_할_일에_안_넣는다() throws Exception {
        var api = new TestApi(mvc);
        var alone = TestLogin.as(mvc, "혼자");
        var newTrip = "{ \"title\": \"나 홀로 경주\", \"destination\": \"경주\" }";
        var trip = api.call(post("/api/trips").session(alone), newTrip, 201);
        var url = "/api/trips/" + trip.get("id").asLong();
        var before = api.call(get("/api/me/trips").session(alone), null, 200).toString();
        assertThat(before).contains("\"invite\"", "\"survey\"");

        var solo = api.call(put(url + "/solo").session(alone), "{ \"on\": true }", 200);
        assertThat(solo.get("solo").asBoolean()).isTrue();
        var after = api.call(get("/api/me/trips").session(alone), null, 200).toString();
        assertThat(after).doesNotContain("\"invite\"", "\"survey\"");

        // 친구가 들어오면 여럿이 쓰는 방으로 돌아간다
        api.join("따라온 친구", trip);
        assertThat(api.call(get(url).session(alone), null, 200).get("solo").asBoolean()).isFalse();
    }

    @Test
    void 둘이_가는_여행이면_설문을_안_묻고_셋째가_들어오면_다시_묻는다() throws Exception {
        var api = new TestApi(mvc);
        var host = TestLogin.as(mvc, "하나");
        var newTrip = "{ \"title\": \"둘이 부산\", \"destination\": \"부산\" }";
        var trip = api.call(post("/api/trips").session(host), newTrip, 201);
        var url = "/api/trips/" + trip.get("id").asLong();
        assertThat(api.call(put(url + "/duo").session(host), "{ \"on\": true }", 200).get("duo").asBoolean()).isTrue();

        // 상대는 설문이 아니라 방으로 바로 들어온다
        var inviteUrl = trip.get("inviteCode").asString();
        assertThat(mvc.perform(get("/join/" + inviteUrl)).andReturn().getResponse().getContentAsString())
                .contains("둘이 가는 여행").doesNotContain("<li>설문 1분</li>");
        var second = TestLogin.as(mvc, "두리");
        var joined = api.call(post("/api/invites/" + inviteUrl).session(second), null, 200);
        assertThat(joined.get("surveyNeeded").asBoolean()).isFalse();
        assertThat(api.call(get("/api/me/trips").session(second), null, 200).toString()).doesNotContain("\"survey\"");
        // 방장이 아니면 못 바꾼다
        api.call(put(url + "/duo").session(second), "{ \"on\": false }", 403);

        var third = TestLogin.as(mvc, "세찌");
        joined = api.call(post("/api/invites/" + inviteUrl).session(third), null, 200);
        assertThat(joined.get("surveyNeeded").asBoolean()).isTrue();
        assertThat(api.call(get(url).session(host), null, 200).get("duo").asBoolean()).isFalse();
        assertThat(api.call(get("/api/me/trips").session(host), null, 200).toString()).contains("\"survey\"");
    }
}
