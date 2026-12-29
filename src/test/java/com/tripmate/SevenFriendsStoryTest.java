package com.tripmate;

import com.tripmate.TestApi.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// 대학 동기 7명 강릉 2박 3일. 실제 단톡방처럼 사람들이 들쭉날쭉 들어오고 답한다.
// 방장 하늘이 방을 만들고 바로 자기 설문을 하고, 제일 빠른 준호가 들어와 설문까지 끝낸 뒤에야 나머지 다섯이 들어온다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SevenFriendsStoryTest {


    @Autowired
    MockMvc mvc;

    private TestApi api;

    @BeforeEach
    void makeApi() {
        api = new TestApi(mvc);
    }

    @Test
    void 늦게_온_다섯이_답해도_먼저_정한_총무와_운전은_그대로다() throws Exception {
        var haneul = TestLogin.as(mvc, "하늘");
        var trip = api.call(post("/api/trips").session(haneul),
                "{ \"title\": \"강릉 2박 3일\", \"destination\": \"강릉\" }", 201);
        var tripId = trip.get("id").asLong();
        var host = new Person("하늘", haneul, trip.get("meId").asLong());

        // 하늘은 만들자마자 자기 설문, 준호는 1분 만에 들어와 설문
        api.survey(tripId, host, false, "PLANNER");
        var junho = api.join("준호", trip);
        api.survey(tripId, junho, true, "OUTLINE");

        // 나머지 다섯은 저녁에 들어와 설문
        var late = new ArrayList<Person>();
        for (var name : List.of("소연", "민재", "예진", "태오", "다인")) late.add(api.join(name, trip));
        for (var i = 0; i < late.size(); i++) api.survey(tripId, late.get(i), i == 0, "SPONTANEOUS");

        var board = api.call(get("/api/trips/" + tripId + "/roles").session(haneul), null, 200);
        // 총무 하늘, 운전 준호. 일곱이면 차가 두 대 필요해 차 있는 소연이 하나 더 맡는다
        var assigned = new ArrayList<Long>();
        board.get("assignments").forEach(card -> assigned.add(card.get("memberId").asLong()));
        assertThat(assigned).containsExactlyInAnyOrder(host.memberId(), junho.memberId(), late.get(0).memberId());
    }
}
