package com.tripmate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 여러 무리에 맞게 굴러가나: 둘이 당일치기, 15명 4박, 차 없음, 아무도 술을 안 마심
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FlexibilityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate D1 = LocalDate.now().plusDays(30);

    @Autowired
    MockMvc mvc;

    record Person(MockHttpSession session, long memberId) {
    }

    // 방 하나: 방 번호와 참여자(첫 사람이 방장)
    record Room(long tripId, List<Person> people) {
    }

    private Room room(String prefix, int size, LocalDate start, LocalDate end) throws Exception {
        var host = TestLogin.as(mvc, prefix + "방장");
        var body = "{ \"title\": \"" + prefix + "\", \"destination\": \"강릉\", \"startDate\": \"" + start
                + "\", \"endDate\": \"" + end + "\" }";
        var trip = JSON.readTree(mvc.perform(post("/api/trips").session(host)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        var tripId = trip.get("id").asLong();
        var people = new ArrayList<Person>();
        people.add(new Person(host, trip.get("meId").asLong()));
        for (var i = 1; i < size; i++) {
            var session = TestLogin.as(mvc, prefix + i);
            mvc.perform(post("/api/invites/" + trip.get("inviteCode").asString()).session(session))
                    .andExpect(status().isOk());
            people.add(new Person(session, read(session, "/api/trips/" + tripId).get("meId").asLong()));
        }
        return new Room(tripId, people);
    }

    private JsonNode read(MockHttpSession session, String url) throws Exception {
        return JSON.readTree(mvc.perform(get(url).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private void survey(long tripId, Person person, boolean hasCar) throws Exception {
        var url = "/api/trips/" + tripId + "/members/" + person.memberId() + "/survey";
        mvc.perform(put(url).session(person.session())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": %s, "separateDeparture": false,
                          "departure": %s, "mobilityLimited": false, "avoid": [] }""".formatted(hasCar, hasCar ? "\"서울\"" : "null")))
                .andExpect(status().isOk());
    }

    @Test
    void 둘이_당일치기면_아침_장보기는_빠지고_차가_없으면_총무만() throws Exception {
        var room = room("당일", 2, D1, D1);
        var tripId = room.tripId();
        var two = room.people();
        for (var person : two) survey(tripId, person, false);
        var roles = read(two.get(0).session(), "/api/trips/" + tripId + "/roles");
        assertThat(roles.get("assignments").size()).isEqualTo(1);
        mvc.perform(get("/api/trips/" + tripId + "/shopping").session(two.get(1).session()))
                .andExpect(jsonPath("$.nights").value(0))
                .andExpect(jsonPath("$.items[*].key", not(hasItem("RICE"))))
                // 둘이 600g: 삼겹살 420g → 400g, 목살은 나머지 200g
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].quantity").value(hasItem("400g")))
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_NECK')].quantity").value(hasItem("200g")));
        mvc.perform(post("/api/trips/" + tripId + "/room-draw").session(two.get(1).session())
                .contentType(MediaType.APPLICATION_JSON).content("{ \"rooms\": 2 }")).andExpect(status().isOk());
    }

    @Test
    void 열다섯_명_4박이면_양이_늘고_방은_고르게() throws Exception {
        var room = room("긴여행", 15, D1, D1.plusDays(4));
        var tripId = room.tripId();
        var many = room.people();
        var board = read(many.get(3).session(), "/api/trips/" + tripId + "/shopping");
        assertThat(board.get("people").asInt()).isEqualTo(15);
        assertThat(board.get("nights").asInt()).isEqualTo(4);
        var draw = JSON.readTree(mvc.perform(post("/api/trips/" + tripId + "/room-draw").session(many.get(5).session())
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"rooms\": 4 }"))
                .andReturn().getResponse().getContentAsString());
        var sizes = new ArrayList<Integer>();
        draw.get("roomDraw").get("rooms").forEach(drawn -> sizes.add(drawn.size()));
        assertThat(sizes).containsExactlyInAnyOrder(4, 4, 4, 3);
    }

    @Test
    void 차가_없고_아무도_술을_안_마셔도_막히지_않는다() throws Exception {
        var room = room("기차여행", 4, D1, D1.plusDays(1));
        var tripId = room.tripId();
        var group = room.people();
        for (var person : group) {
            survey(tripId, person, false);
            var url = "/api/trips/" + tripId + "/members/" + person.memberId() + "/drinks";
            mvc.perform(put(url).session(person.session())
                            .contentType(MediaType.APPLICATION_JSON).content("{ \"drinks\": false }"))
                    .andExpect(status().isOk());
        }
        // 교통비는 "차를 가져가는 사람이 없어요" 안내(200), 장보기에는 술 줄이 없다
        mvc.perform(get("/api/trips/" + tripId + "/roles/travel").session(group.get(1).session()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/trips/" + tripId + "/shopping").session(group.get(1).session()))
                .andExpect(jsonPath("$.drinkers").value(0))
                .andExpect(jsonPath("$.items[*].key", not(hasItem("SOJU"))));
        // 기차표는 정산 "기타"로 적으면 모두가 나눈다
        mvc.perform(post("/api/trips/" + tripId + "/expenses").session(group.get(0).session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"OTHER\", \"memo\": \"KTX 4장\", \"amount\": 200000 }"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transfers.length()").value(3));
    }
}
