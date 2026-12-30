package com.tripmate.component;

import com.tripmate.entity.AppUser;
import com.tripmate.entity.Member;
import com.tripmate.entity.Trip;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.hamcrest.Matchers.startsWith;

// 카카오·오피넷 응답 JSON 을 우리 그릇이 제대로 읽는지. 실제 서버 대신 MockRestServiceServer 가 답한다
class ExternalClientTest {

    // 예시 방 1 의 민지(계정 2). ClaudeClient 한도는 계정 id 와 방 id 로 센다
    private static final Member MINJI = seat(1L, 2L);

    private static Member seat(long tripId, long userId) {
        var trip = new Trip("겨울 펜션", "가평", null, null);
        ReflectionTestUtils.setField(trip, "id", tripId);
        var user = new AppUser("test:" + userId, "친구" + userId, null);
        ReflectionTestUtils.setField(user, "id", userId);
        return trip.addMember(user, "친구" + userId, false);
    }

    private static void loginAsGuest() {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("guest:1", null,
                AuthorityUtils.createAuthorityList("ROLE_GUEST")));
        SecurityContextHolder.setContext(context);
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate)
            .ignoreExpectOrder(true).build();

    @Test
    void 주소로_못_찾으면_장소_이름으로_찾는다() {
        server.expect(requestTo(startsWith("https://dapi.kakao.com/v2/local/search/address.json")))
                .andExpect(header("Authorization", "KakaoAK test-key"))
                .andRespond(withSuccess("{ \"documents\": [], \"meta\": { \"total_count\": 0 } }",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith("https://dapi.kakao.com/v2/local/search/keyword.json")))
                .andRespond(withSuccess("""
                        { "documents": [ { "place_name": "강남역 2호선", "x": "127.0276", "y": "37.4979" } ] }
                        """, MediaType.APPLICATION_JSON));

        var point = new KakaoMapClient(restTemplate, "test-key").find("강남역");

        assertThat(point).contains(new KakaoMapClient.Point(127.0276, 37.4979));
    }

    @Test
    void 길찾기_요약에서_거리_시간_통행료만_꺼낸다() {
        server.expect(requestTo(startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withSuccess("""
                        { "trans_id": "x", "routes": [ { "result_code": 0, "result_msg": "길찾기 성공",
                          "summary": { "distance": 62310, "duration": 4210, "fare": { "taxi": 70000, "toll": 3200 } } } ] }
                        """, MediaType.APPLICATION_JSON));

        var drive = new KakaoMapClient(restTemplate, "test-key")
                .drive(new KakaoMapClient.Point(126.9, 37.5), new KakaoMapClient.Point(127.5, 37.8));

        assertThat(drive).contains(new KakaoMapClient.Drive(62310, 4210, 3200));
    }

    @Test
    void 지도에_그릴_길은_도로_좌표와_많이_달리는_도로_이름을_준다() {
        server.expect(requestTo(startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withSuccess("""
                        { "routes": [ { "result_code": 0, "summary": { "distance": 9100, "duration": 600 },
                          "sections": [ { "roads": [
                            { "name": "", "distance": 100, "vertexes": [128.60, 35.87, 128.61, 35.86] },
                            { "name": "동대구로", "distance": 1500, "vertexes": [128.62, 35.85] },
                            { "name": "골목길", "distance": 200, "vertexes": [128.63, 35.84] },
                            { "name": "중앙고속도로", "distance": 5000, "vertexes": [128.64, 35.83] },
                            { "name": "낙동대로", "distance": 2300, "vertexes": [128.65, 35.82] } ] } ] } ] }
                        """, MediaType.APPLICATION_JSON));

        var road = new KakaoMapClient(restTemplate, "test-key")
                .road(new KakaoMapClient.Point(128.6, 35.87), new KakaoMapClient.Point(128.65, 35.82)).orElseThrow();

        assertThat(road.roadNames()).containsExactly("동대구로", "중앙고속도로", "낙동대로");
        assertThat(road.path()).hasSize(6).startsWith(new KakaoMapClient.Point(128.60, 35.87))
                .endsWith(new KakaoMapClient.Point(128.65, 35.82));
    }

    @Test
    void 길을_못_찾거나_서버가_실패하면_빈_값() {
        server.expect(requestTo(startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withSuccess("{ \"routes\": [ { \"result_code\": 104, \"result_msg\": \"너무 가까움\" } ] }",
                        MediaType.APPLICATION_JSON));
        var client = new KakaoMapClient(restTemplate, "test-key");
        var point = new KakaoMapClient.Point(127.0, 37.5);

        assertThat(client.drive(point, point)).isEmpty();

        // 키가 틀리면(401) 주소·장소 두 길 다 막힌다. 둘 다 빈 값으로 넘기고 예외를 밖으로 내지 않는다
        server.reset();
        server.expect(ExpectedCount.times(2), requestTo(startsWith("https://dapi.kakao.com")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(client.find("가평")).isEqualTo(Optional.empty());
        server.verify();
    }

    @Test
    void 길이_없다는_답은_기억하고_서버가_실패한_것은_다시_묻는다() {
        var directions = "https://apis-navi.kakaomobility.com/v1/directions";
        server.expect(ExpectedCount.once(), requestTo(startsWith(directions)))
                .andRespond(withSuccess("{ \"routes\": [ { \"result_code\": 104 } ] }", MediaType.APPLICATION_JSON));
        var client = new KakaoMapClient(restTemplate, "test-key");
        var start = new KakaoMapClient.Point(127.0, 37.5);

        // 섬처럼 길이 없는 곳은 화면을 열 때마다 하루 한도를 쓰지 않는다
        for (int i = 0; i < 2; i++) assertThat(client.drive(start, start)).isEmpty();
        server.verify();

        server.reset();
        server.expect(ExpectedCount.twice(), requestTo(startsWith(directions)))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        var stay = new KakaoMapClient.Point(127.5, 37.8);
        for (int i = 0; i < 2; i++) assertThat(client.drive(start, stay)).isEmpty();
        server.verify();
    }

    // 105·106 은 출발지·도착지 앞 도로가 사고나 공사로 지금만 막혔다는 답이다
    @ParameterizedTest
    @ValueSource(ints = {105, 106})
    void 지금만_막힌_길은_기억하지_않고_다시_묻는다(int resultCode) {
        var directions = "https://apis-navi.kakaomobility.com/v1/directions";
        server.expect(requestTo(startsWith(directions))).andRespond(withSuccess(
                "{ \"routes\": [ { \"result_code\": " + resultCode + " } ] }", MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(directions))).andRespond(withSuccess("""
                { "routes": [ { "result_code": 0, "summary": { "distance": 62310, "duration": 4210 } } ] }
                """, MediaType.APPLICATION_JSON));
        var client = new KakaoMapClient(restTemplate, "test-key");
        var start = new KakaoMapClient.Point(127.0, 37.5);
        var stay = new KakaoMapClient.Point(127.5, 37.8);

        assertThat(client.drive(start, stay)).isEmpty();
        assertThat(client.drive(start, stay)).contains(new KakaoMapClient.Drive(62310, 4210, 0));
    }

    @Test
    void 숙소_이름에_방_지역을_붙여_숙박_장소만_찾는다() {
        server.expect(requestTo(startsWith("https://dapi.kakao.com/v2/local/search/keyword.json")))
                .andExpect(requestTo(org.hamcrest.Matchers.containsString("category_group_code=AD5")))
                .andRespond(withSuccess("""
                        { "documents": [
                          { "id": "1", "place_name": "브룩스펜션", "address_name": "경기 가평군 가평읍",
                            "x": "127.50", "y": "37.82" },
                          { "id": "2", "place_name": "브룩5", "address_name": "경기 가평군 가평읍 금대리",
                            "x": "127.51", "y": "37.83" } ] }
                        """, MediaType.APPLICATION_JSON));

        var stay = new KakaoMapClient(restTemplate, "test-key").findStay("BROOK5(브룩5)", "가평");

        assertThat(stay.map(KakaoMapClient.Stay::pageUrl)).contains("https://place.map.kakao.com/2");
        assertThat(stay.map(KakaoMapClient.Stay::point)).contains(new KakaoMapClient.Point(127.51, 37.83));
    }

    @Test
    void 숙소_종류_낱말만_같으면_다른_숙소로_본다() {
        var stays = List.of(new KakaoMapClient.Stay("1", "가평펜션", "경기 가평군", 127.3, 37.8),
                new KakaoMapClient.Stay("2", "하늘 풀빌라", "경기 가평군", 127.3, 37.8));

        assertThat(KakaoMapClient.pickStay(stays, "가평 숲속펜션", "가평")).isEmpty();
    }

    @Test
    void 이름이_같은_숙소가_여럿이면_방_지역에_있는_것을_고른다() {
        var stays = List.of(new KakaoMapClient.Stay("1", "솔향기펜션", "강원 강릉시", 127.3, 37.8),
                new KakaoMapClient.Stay("2", "솔향기펜션", "경기 가평군 북면", 127.3, 37.8));

        assertThat(KakaoMapClient.pickStay(stays, "솔향기 펜션", "가평").map(KakaoMapClient.Stay::id)).contains("2");
    }

    @Test
    void 키가_없으면_부르지_않는다() {
        var client = new KakaoMapClient(restTemplate, "unset");

        assertThat(client.ready()).isFalse();
        assertThat(client.find("가평")).isEmpty();
        server.verify();
    }

    @Test
    void 오피넷은_text_html_로_와도_휘발유_값만_꺼내고_실패하면_어림값() {
        server.expect(requestTo(startsWith("https://www.opinet.co.kr/api/avgAllPrice.do")))
                .andRespond(withSuccess("""
                        { "RESULT": { "OIL": [
                          { "TRADE_DT": "20261120", "PRODCD": "B034", "PRODNM": "고급휘발유", "PRICE": "1950.10" },
                          { "TRADE_DT": "20261120", "PRODCD": "B027", "PRODNM": "휘발유", "PRICE": "1854.46" } ] } }
                        """, MediaType.TEXT_HTML));
        var mapper = JsonMapper.builder().build();
        var client = new FuelPriceClient(restTemplate, mapper, "test-key", 1700);

        assertThat(client.gasoline()).isEqualTo(new FuelPriceClient.Price(1854, "오피넷 전국 평균"));
        // 한 시간 안에 다시 물으면 기억한 값. 가짜 서버는 한 번만 답하므로 또 부르면 여기서 깨진다
        assertThat(client.gasoline()).isEqualTo(new FuelPriceClient.Price(1854, "오피넷 전국 평균"));
        assertThat(new FuelPriceClient(restTemplate, mapper, "unset", 1700).gasoline())
                .isEqualTo(new FuelPriceClient.Price(1700, "어림값"));
    }

    @Test
    void Claude_는_키_판_대체_모델을_머리글과_본문에_실어_부른다() {
        server.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(header("x-api-key", "test-key"))
                .andExpect(header("anthropic-version", "2026-10-21"))
                .andExpect(header("anthropic-beta", "server-side-fallback-2026-07-01"))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.fallbacks").value("default"))
                .andRespond(withSuccess("""
                        { "stop_reason": "end_turn", "content": [
                          { "type": "thinking", "thinking": "" }, { "type": "text", "text": " 안녕하세요 " } ] }
                        """, MediaType.APPLICATION_JSON));
        var json = JsonMapper.builder().build();
        var client = new ClaudeClient(restTemplate, json, "test-key", "claude-opus-5-5", 1_000_000);

        var reply = client.send(MINJI, client.newRequest(100, "시험"));

        assertThat(ClaudeClient.textOf(reply)).isEqualTo("안녕하세요");
        assertThat(new ClaudeClient(restTemplate, json, "unset", "m", 1_000_000).enabled()).isFalse();
    }

    @Test
    void Claude_는_한_사람이_한_시간에_20번까지() {
        server.expect(ExpectedCount.times(20), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("{ \"content\": [] }", MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);

        for (int i = 0; i < 20; i++) client.send(MINJI, client.newRequest(100, "시험"));
        assertThat(client.left(MINJI)).isZero();

        assertThatThrownBy(() -> client.send(MINJI, client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);
        server.verify();
    }

    @Test
    void 서버_전체가_하루에_쓴_토큰이_한도를_넘으면_다음_날까지_429() {
        server.expect(ExpectedCount.once(), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("""
                        { "content": [], "usage": { "input_tokens": 600, "cache_creation_input_tokens": 300,
                          "cache_read_input_tokens": 5000, "output_tokens": 200 } }
                        """, MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1000);

        // 캐시에서 읽은 5000 은 안 세고 600 + 300 + 200 = 1100 이라 한도 1000 을 넘었다
        client.send(MINJI, client.newRequest(100, "시험"));

        assertThatThrownBy(() -> client.sendMore(seat(2L, 3L), client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);
        server.verify();
    }

    @Test
    void 한_사람은_하루_토큰의_4분의_1까지만_쓰고_다른_사람은_그대로_쓴다() {
        server.expect(ExpectedCount.twice(), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("""
                        { "content": [], "usage": { "input_tokens": 200, "output_tokens": 100 } }
                        """, MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1000);

        client.send(MINJI, client.newRequest(100, "시험"));

        assertThatThrownBy(() -> client.sendMore(MINJI, client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);
        client.send(seat(1L, 3L), client.newRequest(100, "시험"));
        server.verify();
        // 화면은 이것으로 "조금 뒤에"가 아니라 "내일" 다시 물어보라고 한다
        assertThat(client.isDoneToday(MINJI)).isTrue();
        assertThat(client.isDoneToday(seat(1L, 4L))).isFalse();
    }

    @Test
    void 손님은_모두_합쳐_하루_토큰의_절반까지라_로그인한_사람_몫이_남는다() {
        server.expect(ExpectedCount.times(4), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("""
                        { "content": [], "usage": { "input_tokens": 150, "output_tokens": 50 } }
                        """, MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1000);

        loginAsGuest();
        for (long user = 11; user <= 13; user++) client.send(seat(1L, user), client.newRequest(100, "시험"));
        assertThatThrownBy(() -> client.send(seat(1L, 14L), client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);

        logout();
        client.send(MINJI, client.newRequest(100, "시험"));
        server.verify();
    }

    @Test
    void 답을_기다리는_요청이_서른_개면_그다음은_503() {
        // 가짜 AI 가 답하기 전에 또 부른다. 서른 겹이 모두 기다리는 중이라 서른한 번째는 AI 까지 가지 않는다
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);
        var twoRounds = ExpectedCount.times(ClaudeClient.MAX_WAITING * 2);
        server.expect(twoRounds, requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(request -> {
                    client.sendMore(MINJI, client.newRequest(100, "시험"));
                    return withSuccess().createResponse(request);
                });

        // 끝나면 자리를 돌려주므로 한 번 더 해도 서른 겹까지 들어간다
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.sendMore(MINJI, client.newRequest(100, "시험")))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        }
        server.verify();
    }

    @Test
    void 빈자리가_없어_못_보낸_질문은_내_횟수에서_안_뺀다() {
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);
        var friend = seat(2L, 14L);
        var waiting = new AtomicInteger();
        server.expect(ExpectedCount.times(ClaudeClient.MAX_WAITING), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(request -> {
                    if (waiting.incrementAndGet() < ClaudeClient.MAX_WAITING) {
                        client.sendMore(MINJI, client.newRequest(100, "시험"));
                    } else {   // 서른 겹이 다 답을 기다리는 중
                        assertThatThrownBy(() -> client.send(friend, client.newRequest(100, "시험")))
                                .isInstanceOf(ResponseStatusException.class);
                    }
                    return withSuccess("{ \"content\": [] }", MediaType.APPLICATION_JSON).createResponse(request);
                });

        client.sendMore(MINJI, client.newRequest(100, "시험"));

        server.verify();
        assertThat(client.left(friend)).isEqualTo(ClaudeClient.PER_HOUR);
    }

    @Test
    void 답하던_중에_자리가_없으면_잠깐_기다렸다_이어_보낸다() throws InterruptedException {
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);
        var started = new CountDownLatch(ClaudeClient.MAX_WAITING);
        var finish = new CompletableFuture<Void>();
        var oneMore = ExpectedCount.times(ClaudeClient.MAX_WAITING + 1);
        server.expect(oneMore, requestTo("https://api.anthropic.com/v1/messages")).andRespond(request -> {
            started.countDown();
            finish.join();
            return withSuccess("{ \"id\": \"답\" }", MediaType.APPLICATION_JSON).createResponse(request);
        });
        var pool = Executors.newFixedThreadPool(ClaudeClient.MAX_WAITING);
        for (int i = 0; i < ClaudeClient.MAX_WAITING; i++) {
            pool.submit(() -> client.sendMore(MINJI, client.newRequest(100, "시험")));
        }
        started.await();

        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(() -> finish.complete(null));
        var reply = client.sendMore(MINJI, client.newRequest(100, "시험"));

        assertThat(reply.path("id").asString()).isEqualTo("답");
        pool.shutdown();
    }

    @Test
    void Claude_는_한_방이_사람이_달라도_한_시간에_60번까지() {
        server.expect(ExpectedCount.times(61), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("{ \"content\": [] }", MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);

        // 손님 계정을 여럿 만들어 한 방에서 부르는 경우: 세 사람이 20번씩 = 방 한도 60
        for (long user = 11; user <= 13; user++) {
            var friend = seat(1L, user);
            for (int i = 0; i < ClaudeClient.PER_HOUR; i++) client.send(friend, client.newRequest(100, "시험"));
        }
        var fourth = seat(1L, 14L);
        assertThat(client.left(fourth)).isZero();
        assertThatThrownBy(() -> client.send(fourth, client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);

        // 다른 방은 따로 세고, 꽉 찬 방에서 못 물은 것은 내 횟수에서 안 뺀다
        var otherRoom = seat(2L, 14L);
        assertThat(client.left(otherRoom)).isEqualTo(ClaudeClient.PER_HOUR);
        client.send(otherRoom, client.newRequest(100, "시험"));
        server.verify();
    }

    @Test
    void Claude_는_손님이면_한_시간에_5번까지() {
        server.expect(ExpectedCount.times(ClaudeClient.GUEST_PER_HOUR),
                        requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("{ \"content\": [] }", MediaType.APPLICATION_JSON));
        var client = new ClaudeClient(restTemplate, JsonMapper.builder().build(), "test-key", "m", 1_000_000);
        loginAsGuest();

        for (int i = 0; i < ClaudeClient.GUEST_PER_HOUR; i++) client.send(MINJI, client.newRequest(100, "시험"));

        assertThat(client.perHour()).isEqualTo(ClaudeClient.GUEST_PER_HOUR);
        assertThatThrownBy(() -> client.send(MINJI, client.newRequest(100, "시험")))
                .isInstanceOf(ResponseStatusException.class);
        server.verify();
    }
}
