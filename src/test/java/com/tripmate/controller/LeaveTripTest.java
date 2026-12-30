package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import com.tripmate.component.LinkPreview;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 방 나가기·빼기. 예시 방(id 1) 8명: 1 재현(방장), 2 민지, 3 도윤 … 8 시우.
// 못 오게 된 사람을 빼지 못하면 1인 금액이 다 틀린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LeaveTripTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    MemberRepository memberRepository;

    @MockitoBean
    LinkPreview linkPreview;

    @BeforeEach
    void stubPreview() {
        when(linkPreview.fetch(anyString())).thenReturn(new LinkPreview.Result("숲속 독채", null, "개별 바베큐", 300_000));
    }

    private ResultActions leave(String who, long memberId) throws Exception {
        return mvc.perform(delete("/api/trips/1/members/" + memberId).session(TestLogin.as(mvc, who)));
    }

    private ResultActions send(MockHttpSession session, String method, String url, String body) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "PATCH" -> patch(url);
            default -> put(url);
        };
        return mvc.perform(req.session(session).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 나가면_설문_표_장보기_역할이_같이_빠지고_1인_금액이_남은_사람으로_나뉜다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        var stay = send(minji, "POST", "/api/trips/1/stays", "{ \"url\": \"https://stay.example.com/1\" }")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var stayId = JSON.readTree(stay).get("id").asLong();
        send(minji, "PUT", "/api/trips/1/votes/2", "{ \"stayId\": " + stayId + " }")
                .andExpect(status().is2xxSuccessful());
        // 소주는 "내가 살게"만(아직 안 삼), 맥주는 이미 사서 8,000 을 적었다
        send(minji, "PUT", "/api/trips/1/shopping/items/SOJU", "{ \"amount\": null }")
                .andExpect(status().is2xxSuccessful());
        send(minji, "PUT", "/api/trips/1/shopping/items/BEER", "{ \"amount\": 8000 }")
                .andExpect(status().is2xxSuccessful());
        send(minji, "PUT", "/api/trips/1/members/2/survey", """
                { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                  "departure": null, "mobilityLimited": false, "avoid": [] }""").andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/trips/1/roles/recommend").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().is2xxSuccessful());
        send(minji, "PUT", "/api/trips/1/members/2/dates", "{ \"dates\": [\"" + LocalDate.now().plusDays(10) + "\"] }")
                .andExpect(status().is2xxSuccessful());

        leave("민지", 2).andExpect(status().isNoContent());
        assertThat(memberRepository.findById(2L).orElseThrow().getAvailableDates()).isEmpty();

        var siwoo = TestLogin.as(mvc, "시우");
        mvc.perform(get("/api/trips/1").session(siwoo)).andExpect(jsonPath("$.members", hasSize(7)));
        mvc.perform(get("/api/trips/1/roles").session(siwoo))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)]", hasSize(0)));
        mvc.perform(get("/api/trips/1/stays").session(siwoo))
                .andExpect(jsonPath("$.stays", hasSize(1)))          // 올린 숙소는 남는다
                .andExpect(jsonPath("$.stays[0].voterIds", hasSize(0)));
        mvc.perform(get("/api/trips/1/shopping").session(siwoo))
                .andExpect(jsonPath("$.people").value(7))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].buyerId").value(contains((Object) null)))
                // 이미 산 줄은 남는다. 그 돈은 정산에서 민지가 돌려받는다
                .andExpect(jsonPath("$.items[?(@.key == 'BEER')].buyerId").value(contains(2)));
        // 나간 사람은 방을 못 본다
        mvc.perform(get("/api/trips/1").session(minji)).andExpect(status().isNotFound());
    }

    @Test
    void 나갔다가_초대_링크로_다시_오면_돌아온다() throws Exception {
        var code = JSON.readTree(mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "민지")))
                .andReturn().getResponse().getContentAsString()).get("inviteCode").asString();
        send(TestLogin.as(mvc, "민지"), "PUT", "/api/trips/1/members/2/survey", """
                { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                  "departure": null, "mobilityLimited": false, "avoid": [] }""").andExpect(status().is2xxSuccessful());
        leave("민지", 2).andExpect(status().isNoContent());
        mvc.perform(post("/api/invites/" + code).session(TestLogin.as(mvc, "민지"))).andExpect(status().isOk());
        // 나갈 때 설문 답이 지워졌으니 "설문 끝남"도 아니다(다시 받는다)
        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.members", hasSize(8)))
                .andExpect(jsonPath("$.members[?(@.id == 2)].surveyDone").value(contains(false)));
    }

    @Test
    void 방장은_남을_뺄_수_있고_참여자는_못_뺀다() throws Exception {
        leave("민지", 3).andExpect(status().isForbidden());
        leave("재현", 3).andExpect(status().isNoContent());
        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "민지"))).andExpect(jsonPath("$.members", hasSize(7)));
    }

    @Test
    void 방장이_나가면_다음_사람이_방장() throws Exception {
        leave("재현", 1).andExpect(status().isNoContent());
        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.members[0].name").value("민지"))
                .andExpect(jsonPath("$.members[0].host").value(true));
    }

    @Test
    void 혼자_남은_방은_못_나간다() throws Exception {
        var alone = TestLogin.as(mvc, "혼자");
        var trip = send(alone, "POST", "/api/trips", "{ \"title\": \"혼자 여행\" }")
                .andReturn().getResponse().getContentAsString();
        var node = JSON.readTree(trip);
        var url = "/api/trips/" + node.get("id").asLong() + "/members/" + node.get("meId").asLong();
        mvc.perform(delete(url).session(alone)).andExpect(status().isBadRequest());
    }

    // 어제 떠나 내일 돌아온다
    private void tripHasStarted() {
        var today = LocalDate.now();
        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today.minusDays(1), today.plusDays(1));
    }

    private void pay(String who, String kind, int amount) throws Exception {
        var body = "{ \"kind\": \"" + kind + "\", \"amount\": " + amount + " }";
        send(TestLogin.as(mvc, who), "POST", "/api/trips/1/expenses", body).andExpect(status().isCreated());
    }

    private JsonNode settlement() throws Exception {
        return JSON.readTree(mvc.perform(get("/api/trips/1/settlement").session(TestLogin.as(mvc, "재현")))
                .andReturn().getResponse().getContentAsString());
    }

    // 사람마다 진 몫. 예) { "서연": 10000, "도윤(나감)": 10000 }
    private Map<String, Integer> shares() throws Exception {
        var shareByName = new HashMap<String, Integer>();
        for (var balance : settlement().get("balances")) {
            shareByName.put(balance.get("name").asString(), balance.get("share").asInt());
        }
        return shareByName;
    }

    // 이 사람이 보낼 돈을 다 보냈다고 누른다
    private void sendAll(String who) throws Exception {
        for (var transfer : settlement().get("transfers")) {
            if (!transfer.get("fromName").asString().equals(who)) continue;
            var body = "{ \"fromId\": " + transfer.get("fromId") + ", \"toId\": " + transfer.get("toId")
                    + ", \"amount\": " + transfer.get("amount") + " }";
            send(TestLogin.as(mvc, who), "POST", "/api/trips/1/payments", body).andExpect(status().isCreated());
        }
    }

    @Test
    void 떠나기_전에_나가면_몫이_빠지고_떠난_뒤에_나가면_몫이_남는다() throws Exception {
        pay("민지", "FOOD", 80_000);
        leave("시우", 8).andExpect(status().isNoContent());
        assertThat(shares()).containsEntry("서연", 11_429).doesNotContainKey("시우(나감)");   // 80,000 ÷ 7

        tripHasStarted();
        sendAll("도윤");
        leave("도윤", 3).andExpect(status().isNoContent());
        assertThat(shares()).containsEntry("서연", 11_429).containsEntry("도윤(나감)", 11_429);

        // 나간 뒤에 쓴 돈은 남은 여섯이 나눈다
        pay("민지", "OTHER", 60_000);
        assertThat(shares()).containsEntry("서연", 21_429).containsEntry("도윤(나감)", 11_429);
    }

    @Test
    void 떠난_뒤에_나가도_장보기와_기름값_몫은_그대로다() throws Exception {
        tripHasStarted();
        var driverDoyun = "{ \"roleId\": 2, \"version\": null }";
        send(TestLogin.as(mvc, "재현"), "PATCH", "/api/trips/1/roles/assignments/3", driverDoyun)
                .andExpect(status().isOk());
        var minji = TestLogin.as(mvc, "민지");
        send(minji, "PUT", "/api/trips/1/cars/rides/2", "{ \"driverId\": null }").andExpect(status().isOk());
        pay("도윤", "FUEL", 70_000);
        send(TestLogin.as(mvc, "도윤"), "PUT", "/api/trips/1/shopping/items/SOJU", "{ \"amount\": 16000 }")
                .andExpect(status().isOk());
        var before = shares();

        // 나가면 "따로 가요"도 지워진다. 그 전에 몫을 굳히지 않으면 차를 안 탄 민지까지 기름값을 나눈다
        sendAll("민지");
        leave("민지", 2).andExpect(status().isNoContent());

        var after = shares();
        assertThat(after.get("서연")).isEqualTo(before.get("서연"));
        assertThat(after.get("민지(나감)")).isEqualTo(before.get("민지"));
    }

    @Test
    void 떠난_뒤에_옛_링크로_들어온_사람은_방장이_몫까지_뺀다() throws Exception {
        tripHasStarted();
        pay("민지", "FOOD", 80_000);
        var stranger = joinNow("낯선이");
        assertThat(shares()).containsEntry("서연", 8_889);   // 80,000 ÷ 9

        leave("재현", stranger.memberId()).andExpect(status().isNoContent());

        assertThat(shares()).containsEntry("서연", 10_000).doesNotContainKey("낯선이(나감)");
    }

    @Test
    void 떠난_뒤에_들어온_사람을_빼면_숙소_몫도_안_남는다() throws Exception {
        depositIsNotRefunded();
        tripHasStarted();
        pay("민지", "STAY", 720_000);
        var stranger = joinNow("낯선이");
        assertThat(shares()).containsEntry("서연", 80_000);   // 720,000 ÷ 9

        leave("재현", stranger.memberId()).andExpect(status().isNoContent());

        assertThat(shares()).containsEntry("서연", 90_000).doesNotContainKey("낯선이(나감)");
    }

    @Test
    void 못_간다고_나갔다가_떠난_뒤에_다시_들어온_사람도_방장이_몫까지_뺀다() throws Exception {
        leave("시우", 8).andExpect(status().isNoContent());
        tripHasStarted();
        pay("민지", "FOOD", 70_000);
        joinNow("시우");
        assertThat(shares()).containsEntry("서연", 8_750);    // 70,000 ÷ 8

        leave("재현", 8).andExpect(status().isNoContent());

        assertThat(shares()).containsEntry("서연", 10_000).doesNotContainKey("시우(나감)");
    }

    @Test
    void 여행_중에_나갔다_온_친구는_보낼_돈이_남으면_못_뺀다() throws Exception {
        tripHasStarted();
        leave("시우", 8).andExpect(status().isNoContent());
        joinNow("시우");
        pay("민지", "FOOD", 80_000);

        leave("재현", 8).andExpect(status().isConflict());
    }

    @Test
    void 예약금을_안_돌려주는_방은_떠나기_전에_나간_사람의_숙소_몫이_남이_나가도_그대로다() throws Exception {
        depositIsNotRefunded();
        leave("서연", 4).andExpect(status().isNoContent());
        tripHasStarted();
        pay("민지", "STAY", 800_000);
        sendAll("도윤");

        leave("도윤", 3).andExpect(status().isNoContent());

        assertThat(shares()).containsEntry("재현", 100_000)
                .containsEntry("서연(나감)", 100_000).containsEntry("도윤(나감)", 100_000);
    }

    @Test
    void 고른_사람이_다_빠진_줄도_나갈_때_굳는다() throws Exception {
        var body = "{ \"kind\": \"FOOD\", \"amount\": 60000, \"sharerIds\": [4, 5] }";
        send(TestLogin.as(mvc, "민지"), "POST", "/api/trips/1/expenses", body).andExpect(status().isCreated());
        leave("서연", 4).andExpect(status().isNoContent());
        leave("하준", 5).andExpect(status().isNoContent());
        tripHasStarted();
        assertThat(shares()).containsEntry("재현", 10_000);   // 남은 여섯이 나눈다

        sendAll("도윤");
        leave("도윤", 3).andExpect(status().isNoContent());

        assertThat(shares()).containsEntry("재현", 10_000).containsEntry("도윤(나감)", 10_000);
    }

    @Test
    void 떠난_뒤_나간_사람은_낸_사람과_나눌_사람으로_고를_수_있다() throws Exception {
        leave("시우", 8).andExpect(status().isNoContent());
        tripHasStarted();
        leave("도윤", 3).andExpect(status().isNoContent());

        var left = settlement().get("leftMembers");
        assertThat(left).hasSize(1);
        assertThat(left.get(0).get("name").asString()).isEqualTo("도윤(나감)");
        var host = TestLogin.as(mvc, "재현");
        var lunch = "{ \"kind\": \"FOOD\", \"amount\": 20000, \"payerId\": 3, \"sharerIds\": [3, 4] }";
        send(host, "POST", "/api/trips/1/expenses", lunch).andExpect(status().isCreated());
        assertThat(shares()).containsEntry("도윤(나감)", 10_000).containsEntry("서연", 10_000);

        // 떠나기 전에 나간 사람은 같이 쓴 돈이 없다
        var wrong = "{ \"kind\": \"FOOD\", \"amount\": 30000, \"sharerIds\": [4, 8] }";
        send(host, "POST", "/api/trips/1/expenses", wrong).andExpect(status().isBadRequest());
    }

    @Test
    void 예약금을_안_돌려주는_방에_다시_왔다가_빠진_사람은_숙소_몫만_남는다() throws Exception {
        depositIsNotRefunded();
        leave("서연", 4).andExpect(status().isNoContent());
        tripHasStarted();
        pay("민지", "STAY", 800_000);
        joinNow("서연");
        pay("민지", "FOOD", 70_000);

        leave("재현", 4).andExpect(status().isNoContent());

        // 숙소 800,000 ÷ 8, 밥값은 남은 일곱이 70,000 ÷ 7
        assertThat(shares()).containsEntry("서연(나감)", 100_000).containsEntry("재현", 110_000);
    }

    @Test
    void 미루기_전에_들어온_친구도_미룬_여행에서는_보낼_돈이_남으면_못_뺀다() throws Exception {
        tripHasStarted();
        var friend = joinNow("늦잠");
        var today = LocalDate.now();
        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today.plusDays(7), today.plusDays(8));
        tripHasStarted();   // 미룬 날이 되어 떠났다
        pay("민지", "FOOD", 80_000);

        leave("재현", friend.memberId()).andExpect(status().isConflict());
    }

    @Test
    void 나갔던_친구가_돌아와도_그_전에_굳은_줄이_있다고_알린다() throws Exception {
        tripHasStarted();
        assertThat(settlement().get("sharersKept").asBoolean()).isFalse();
        leave("시우", 8).andExpect(status().isNoContent());
        joinNow("시우");

        assertThat(settlement().get("leftMembers")).isEmpty();
        assertThat(settlement().get("sharersKept").asBoolean()).isTrue();
    }

    // 규칙 "예약금 안 돌려줘요": 못 오게 된 사람도 숙소값은 같이 낸다
    private void depositIsNotRefunded() throws Exception {
        var rules = "{ \"driverPaysFuel\": false, \"refundNoShow\": false, \"drinksSeparate\": false }";
        send(TestLogin.as(mvc, "재현"), "PUT", "/api/trips/1/rules", rules).andExpect(status().isOk());
    }

    @Test
    void 떠나는_날_들어온_친구는_보낼_돈이_남으면_방장도_못_뺀다() throws Exception {
        var today = LocalDate.now();
        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today, today.plusDays(1));
        var friend = joinNow("늦잠");
        pay("민지", "FOOD", 80_000);

        leave("재현", friend.memberId()).andExpect(status().isConflict());
    }

    private TestApi.Person joinNow(String name) throws Exception {
        var trip = JSON.readTree(mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "재현")))
                .andReturn().getResponse().getContentAsString());
        return new TestApi(mvc).join(name, trip);
    }
}
