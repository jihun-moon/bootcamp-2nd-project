package com.tripmate;

import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 여러 사람이 방을 처음부터 끝까지 쓰는 시험(ScenarioTest, SevenFriendsStoryTest)이 같이 쓰는 API 부르기.
// 시험마다 @BeforeEach 에서 new TestApi(mvc) 로 하나 만든다
public class TestApi {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    // 사람 한 명: 이름, 로그인 세션, 이 방에서의 참여자 id
    public record Person(String name, MockHttpSession session, long memberId) {
    }

    private final MockMvc mvc;

    public TestApi(MockMvc mvc) {
        this.mvc = mvc;
    }

    // 상태 코드를 확인하고 응답 JSON 을 돌려준다. 본문이 없으면 null
    public JsonNode call(MockHttpServletRequestBuilder request, String body, int expected) throws Exception {
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        var text = mvc.perform(request).andExpect(status().is(expected))
                .andReturn().getResponse().getContentAsString();
        return text.isBlank() ? null : JSON.readTree(text);
    }

    // 초대 링크로 들어와 방에서 내 참여자 id 를 받는다
    public Person join(String name, JsonNode trip) throws Exception {
        var session = TestLogin.as(mvc, name);
        call(post("/api/invites/" + trip.get("inviteCode").asString()).session(session), null, 200);
        var me = call(get("/api/trips/" + trip.get("id").asLong()).session(session), null, 200);
        return new Person(name, session, me.get("meId").asLong());
    }

    // 설문 하나. 차가 있으면 서울 마포구에서 출발한다
    public void survey(long tripId, Person person, boolean hasCar, String planning) throws Exception {
        var body = """
                { "activity": "BOTH", "planning": "%s", "hasCar": %s, "separateDeparture": false,
                  "departure": %s, "mobilityLimited": false, "avoid": [] }
                """.formatted(planning, hasCar, hasCar ? "\"서울 마포구\"" : "null");
        var url = "/api/trips/" + tripId + "/members/" + person.memberId() + "/survey";
        call(put(url).session(person.session()), body, 200);
    }
}
