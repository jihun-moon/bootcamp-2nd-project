package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 사는 동네가 달라 차 두 대로 가는 8명. 1 재현(서울 마포, 차), 2 민지(수원, 차), 3 도윤 … 8 시우(기차로 따로).
// 아무도 안 고르면 차마다 고르게 나뉘고, 다른 차가 편한 사람만 옮기고, 기름값은 그 차에 탄 사람끼리 나눈다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CarsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String[] NAMES = {"재현", "민지", "도윤", "서연", "하준", "지우", "예린", "시우"};

    @Autowired
    MockMvc mvc;

    private ResultActions ride(String who, long memberId, Long driverId) throws Exception {
        return mvc.perform(put("/api/trips/1/cars/rides/" + memberId).session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"driverId\": " + driverId + " }"));
    }

    private JsonNode read(String url) throws Exception {
        return JSON.readTree(mvc.perform(get(url).session(TestLogin.as(mvc, "시우")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    // 설문이 다 모이면 차 있는 둘(재현·민지)이 운전 칸에 저절로 들어간다
    @BeforeEach
    void 설문() throws Exception {
        for (var i = 0; i < NAMES.length; i++) {
            var car = i < 2;
            mvc.perform(put("/api/trips/1/members/" + (i + 1) + "/survey").session(TestLogin.as(mvc, NAMES[i]))
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            { "activity": "BOTH", "planning": "OUTLINE", "hasCar": %s, "separateDeparture": false,
                              "departure": %s, "mobilityLimited": false, "avoid": [] }""".formatted(car, car ? "\"서울\"" : "null")))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void 안_고르면_차마다_고르게_나뉜다() throws Exception {
        var cars = read("/api/trips/1/cars").get("cars");
        assertThat(cars.size()).isEqualTo(2);
        assertThat(cars.get(0).get("riderIds").size()).isEqualTo(3);
        assertThat(cars.get(1).get("riderIds").size()).isEqualTo(3);
    }

    @Test
    void 옮기고_따로_가고_차마다_태우는_곳() throws Exception {
        ride("시우", 8, null).andExpect(status().isOk()).andExpect(jsonPath("$.separateIds[0]").value(8));
        ride("하준", 5, 2L).andExpect(status().isOk());
        ride("하준", 3, 2L).andExpect(status().isForbidden());        // 남의 자리는 방장만
        ride("재현", 1, 2L).andExpect(status().isBadRequest());       // 운전자는 자기 차
        var meet = "{ \"time\": \"08:30\", \"place\": \"수원역 4번 출구\" }";
        mvc.perform(put("/api/trips/1/cars/2/meet").session(TestLogin.as(mvc, "서연"))
                .contentType(MediaType.APPLICATION_JSON).content(meet)).andExpect(status().isForbidden());
        mvc.perform(put("/api/trips/1/cars/2/meet").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content(meet))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cars[1].meetPlace").value("수원역 4번 출구"));

        var cars = read("/api/trips/1/cars").get("cars");
        assertThat(cars.get(0).get("riderIds").toString()).isEqualTo("[3,7]");
        assertThat(cars.get(1).get("riderIds").toString()).isEqualTo("[4,5,6]");
    }

    @Test
    void 차에_안_적었으면_방장이_먼저_정한_곳이_차마다_나오고_적은_차는_그것만_나온다() throws Exception {
        mvc.perform(put("/api/trips/1/meet").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"time\": \"08:00\", \"place\": \"합정역\" }")).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/cars/2/meet").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"place\": \"수원역\" }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cars[0].meetPlace").value("합정역"))
                .andExpect(jsonPath("$.cars[0].meetTime").value("08:00:00"))
                .andExpect(jsonPath("$.cars[1].meetPlace").value("수원역"))
                .andExpect(jsonPath("$.cars[1].meetTime").isEmpty());
    }

    @Test
    void 기름값은_그_차에_탄_사람끼리_따로_간_사람은_안_낸다() throws Exception {
        ride("시우", 8, null);
        ride("하준", 5, 2L);
        mvc.perform(put("/api/trips/1/rules").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"driverPaysFuel\": false, \"refundNoShow\": null, \"drinksSeparate\": null }"));
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "재현"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"FUEL\", \"memo\": \"마포에서\", \"amount\": 60000 }"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"FUEL\", \"memo\": \"수원에서\", \"amount\": 90000 }"))
                .andExpect(status().isCreated());

        // 재현 차(도윤·예린)는 60,000 ÷ 2, 민지 차(서연·하준·지우)는 90,000 ÷ 3. 보낼 줄도 자기 차 운전자에게
        var sent = new HashMap<String, Integer>();
        for (var transfer : read("/api/trips/1/settlement").get("transfers")) {
            var fromTo = transfer.get("fromName").asString() + "→" + transfer.get("toName").asString();
            sent.put(fromTo, transfer.get("amount").asInt());
        }
        assertThat(sent).containsOnly(Map.entry("도윤→재현", 30_000), Map.entry("예린→재현", 30_000),
                Map.entry("서연→민지", 30_000), Map.entry("하준→민지", 30_000), Map.entry("지우→민지", 30_000));
    }

    @Test
    void 안_고른_사람은_꽉_찬_차를_건너뛴다() throws Exception {
        // 도윤·서연·하준·지우가 재현 차를 골라 재현 차가 5명(꽉 참). 안 고른 예린·시우는 민지 차로
        for (var i = 3; i <= 6; i++) ride(NAMES[i - 1], i, 1L).andExpect(status().isOk());
        var cars = read("/api/trips/1/cars").get("cars");
        assertThat(cars.get(0).get("riderIds").size()).isEqualTo(4);
        assertThat(cars.get(1).get("riderIds").toString()).isEqualTo("[7,8]");
    }

    @Test
    void 기차로_따로_간다고_답하면_처음부터_차값에서_빠진다() throws Exception {
        mvc.perform(put("/api/trips/1/members/8/survey").session(TestLogin.as(mvc, "시우"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": true,
                          "departure": null, "mobilityLimited": false, "avoid": [] }"""))
                .andExpect(status().isOk());
        assertThat(read("/api/trips/1/cars").get("separateIds").toString()).isEqualTo("[8]");

        // 마음이 바뀌어 차를 고르면 그 차에 탄다
        ride("시우", 8, 2L).andExpect(jsonPath("$.separateIds").isEmpty());
    }

    @Test
    void 렌트비는_운전자까지_차에_탄_사람끼리_나눈다() throws Exception {
        ride("시우", 8, null);
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"RENT\", \"memo\": \"카니발 이틀\", \"amount\": 140000 }"))
                .andExpect(status().isCreated());

        var line = read("/api/trips/1/settlement").get("lines").get(0);
        assertThat(line.get("sharerIds").size()).isEqualTo(7);
        assertThat(line.get("sharerIds").toString()).doesNotContain("8");
    }
}
