package com.tripmate;

import com.tripmate.component.LinkPreview;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

// 친구 여럿이 같은 순간에 누르는 경우. 물어보기 단추도 화면과 같은 주소로 저장하니 여기서 같이 막힌다.
// 요청이 정말로 겹쳐야 해서 @Transactional 로 되돌리지 않는다. 예시 방 대신 방을 새로 만들어 쓰고 끝나면 지운다
@SpringBootTest
@AutoConfigureMockMvc
class SameTimeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int PRESSES = 6;
    private static final int ROUNDS = 15;

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    TransactionTemplate transaction;

    @MockitoBean
    LinkPreview linkPreview;

    private MockHttpSession host;
    private MockHttpSession friend;
    private String trip;
    private long hostId;
    private long friendId;

    @BeforeEach
    void 둘이_있는_방을_만든다() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(new LinkPreview.Result("숲속 독채", null, "바베큐", 300_000));
        host = TestLogin.as(mvc, "동시방장");
        friend = TestLogin.as(mvc, "동시친구");
        trip = "/api/trips/" + json(send(host, "POST", "/api/trips", "{ \"title\": \"동시에 누르기\" }")).get("id");
        var code = json(send(host, "GET", trip, null)).get("inviteCode").asString();
        send(friend, "POST", "/api/invites/" + code, null);
        hostId = json(send(host, "GET", trip, null)).get("meId").asLong();
        friendId = json(send(friend, "GET", trip, null)).get("meId").asLong();
    }

    @AfterEach
    void 방을_지운다() throws Exception {
        send(host, "DELETE", trip, null);
    }

    @Test
    void 같은_돈을_동시에_적으면_한_줄만_남고_나머지는_묻는다() throws Exception {
        var body = "{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }";
        var statuses = pressTogether(times(PRESSES, () -> send(host, "POST", trip + "/expenses", body)));

        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(settlement().get("lines")).hasSize(1);
    }

    @Test
    void 보낸_사람과_받은_사람이_동시에_눌러도_한_번만_보낸_것이다() throws Exception {
        send(host, "POST", trip + "/expenses", "{ \"kind\": \"FOOD\", \"amount\": 20000 }");
        var body = "{ \"fromId\": " + friendId + ", \"toId\": " + hostId + ", \"amount\": 10000 }";

        var statuses = pressTogether(List.of(() -> send(host, "POST", trip + "/payments", body),
                () -> send(friend, "POST", trip + "/payments", body),
                () -> send(friend, "POST", trip + "/payments", body)));

        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(settlement().get("payments")).hasSize(1);
        assertThat(settlement().get("transfers")).isEmpty();
    }

    @Test
    void 회비_냈어요를_동시에_여러_번_눌러도_한_번만_낸_것이다() throws Exception {
        send(host, "PUT", trip + "/dues", "{ \"amount\": 50000, \"collectorId\": " + hostId + " }");
        var statuses = pressTogether(times(PRESSES, () -> send(friend, "PUT", trip + "/dues/paid/" + friendId, null)));

        assertThat(statuses).containsOnly(200);
        assertThat(settlement().get("payments")).hasSize(1);
    }

    @Test
    void 같은_이름을_장보기에_동시에_더하면_한_줄만_생긴다() throws Exception {
        var body = "{ \"label\": \"마시멜로\", \"bring\": false }";
        var statuses = pressTogether(times(PRESSES, () -> send(friend, "POST", trip + "/shopping/extras", body)));

        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(json(send(host, "GET", trip + "/shopping", null)).get("extras")).hasSize(1);
    }

    @Test
    void 같은_숙소_링크를_동시에_올리면_후보는_하나다() throws Exception {
        var body = "{ \"url\": \"https://stay.example.com/1\" }";
        var statuses = pressTogether(List.of(() -> send(host, "POST", trip + "/stays", body),
                () -> send(friend, "POST", trip + "/stays", body), () -> send(friend, "POST", trip + "/stays", body)));

        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(json(send(host, "GET", trip + "/stays", null)).get("stays")).hasSize(1);
    }

    @Test
    void 방장이_모이는_곳을_정하는_순간_친구가_방을_뽑아도_둘_다_남는다() throws Exception {
        for (var round = 1; round <= ROUNDS; round++) {
            var meet = "{ \"time\": \"09:00\", \"place\": \"합정역 " + round + "번\" }";
            pressTogether(List.of(() -> send(host, "PUT", trip + "/meet", meet),
                    () -> send(friend, "POST", trip + "/room-draw", "{ \"rooms\": 2 }")));

            var now = json(send(host, "GET", trip, null));
            assertThat(now.at("/meet/place").asString()).isEqualTo("합정역 " + round + "번");
            assertThat(now.at("/roomDraw/count").asInt()).isEqualTo(round);
        }
    }

    @Test
    void 다음_방을_동시에_열면_모두_같은_방으로_간다() throws Exception {
        finishTrip();
        var statuses = pressTogether(List.of(() -> send(host, "POST", trip + "/next", null),
                () -> send(friend, "POST", trip + "/next", null), () -> send(friend, "POST", trip + "/next", null)));

        assertThat(statuses).containsOnlyOnce(201).containsOnly(200, 201);
        var next = json(send(host, "POST", trip + "/next", null)).get("tripId");
        assertThat(send(host, "DELETE", "/api/trips/" + next, null).getStatus()).isEqualTo(204);
    }

    @Test
    void 초대_링크를_두_번_눌러도_한_사람으로_들어온다() throws Exception {
        var code = json(send(host, "GET", trip, null)).get("inviteCode").asString();
        var newcomer = TestLogin.as(mvc, "동시새친구");
        var statuses = pressTogether(times(PRESSES, () -> send(newcomer, "POST", "/api/invites/" + code, null)));

        assertThat(statuses).containsOnly(200);
        assertThat(json(send(host, "GET", trip, null)).get("members")).hasSize(3);
    }

    // 끝난 여행으로 바꾼다. 지난 날짜로는 화면에서 못 정한다
    private void finishTrip() {
        var yesterday = LocalDate.now().minusDays(1);
        var id = Long.valueOf(trip.substring(trip.lastIndexOf('/') + 1));
        transaction.executeWithoutResult(status ->
                tripRepository.findById(id).orElseThrow().updatePeriod(yesterday, yesterday));
    }

    // 모두 준비된 뒤 한꺼번에 보낸다. 돌려주는 것은 상태 코드
    private List<Integer> pressTogether(List<Callable<MockHttpServletResponse>> presses) throws Exception {
        var ready = new CountDownLatch(presses.size());
        var pool = Executors.newFixedThreadPool(presses.size());
        try {
            var waiting = new ArrayList<Future<Integer>>();
            for (var press : presses) {
                waiting.add(pool.submit(() -> {
                    ready.countDown();
                    ready.await();
                    return press.call().getStatus();
                }));
            }
            var statuses = new ArrayList<Integer>();
            for (var each : waiting) statuses.add(each.get());
            return statuses;
        } finally {
            pool.shutdown();
        }
    }

    private static <T> List<Callable<T>> times(int count, Callable<T> press) {
        return Collections.nCopies(count, press);
    }

    private MockHttpServletResponse send(MockHttpSession who, String method, String url, String body) throws Exception {
        var req = request(HttpMethod.valueOf(method), url).session(who);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req).andReturn().getResponse();
    }

    private JsonNode settlement() throws Exception {
        return json(send(host, "GET", trip + "/settlement", null));
    }

    private static JsonNode json(MockHttpServletResponse response) throws Exception {
        return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
}
