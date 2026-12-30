package com.tripmate.controller;

import com.sun.net.httpserver.HttpServer;
import com.tripmate.TestLogin;
import com.tripmate.component.KakaoTalkClient;
import com.tripmate.entity.AppUser;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 카톡 보내기 처음부터 끝까지: 동의 로그인 → 토큰 → 친구 목록 → 메시지. 카카오 자리에는 가짜 서버가 답한다
@SpringBootTest(properties = {"tripmate.kakao.talk=true", "tripmate.kakao.admin-key=test-admin-key"})
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class KakaoTalkTest {

    private static final long HYUNSU = 4000000001L;
    private static final long JAEHYUN = 4000000002L;
    private static final HttpServer LOGIN_SERVER = startLoginServer();

    @Autowired
    MockMvc mvc;
    @Autowired
    AppUserRepository users;
    @Autowired
    TripRepository trips;
    @Autowired
    RestTemplate restTemplate;
    @Autowired
    OAuth2AuthorizedClientService authorizedClients;
    @Autowired
    ClientRegistrationRepository registrations;

    private MockRestServiceServer kakao;
    private Long receiverId;

    // 토큰과 회원 정보만 답하는 가짜 카카오
    private static HttpServer startLoginServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            answer(server, "/token", """
                    { "token_type": "bearer", "access_token": "talk-token", "expires_in": 21599,
                      "scope": "profile_nickname friends talk_message" }""");
            answer(server, "/me", """
                    { "id": %d, "kakao_account": { "profile": { "nickname": "현수" } } }""".formatted(HYUNSU));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void answer(HttpServer server, String path, String json) {
        server.createContext(path, exchange -> {
            var body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(HttpStatus.OK.value(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    @DynamicPropertySource
    static void kakaoAddress(DynamicPropertyRegistry registry) {
        var address = "http://localhost:" + LOGIN_SERVER.getAddress().getPort();
        registry.add("spring.security.oauth2.client.provider.kakao.token-uri", () -> address + "/token");
        registry.add("spring.security.oauth2.client.provider.kakao.user-info-uri", () -> address + "/me");
    }

    @AfterAll
    static void stopLoginServer() {
        LOGIN_SERVER.stop(0);
    }

    // 예시 방에 카카오로 들어온 현수(보내는 사람)와 재현(받는 사람)을 더한다
    @BeforeEach
    void setUp() {
        kakao = MockRestServiceServer.bindTo(restTemplate).build();
        var trip = trips.findById(1L).orElseThrow();
        trip.addMember(users.save(new AppUser("kakao:" + HYUNSU, "현수", null)), "현수", false);
        trip.addMember(users.save(new AppUser("kakao:" + JAEHYUN, "재현이", null)), "재현이", false);
        trips.saveAndFlush(trip);
        receiverId = trip.getMembers().get(trip.getMembers().size() - 1).getId();
    }

    private MockHttpSession agreeToTalk() throws Exception {
        var start = mvc.perform(get("/oauth2/authorization/kakao-talk")).andReturn();
        assertThat(URLDecoder.decode(start.getResponse().getRedirectedUrl(), StandardCharsets.UTF_8))
                .contains("friends talk_message", "/login/oauth2/code/kakao");
        return comeBack(start);
    }

    // 카카오 화면에서 동의하고 돌아온다
    private MockHttpSession comeBack(MvcResult start) throws Exception {
        var session = (MockHttpSession) start.getRequest().getSession();
        mvc.perform(get("/login/oauth2/code/kakao").session(session)
                        .param("code", "code")
                        .param("state", stateOf(start)))
                .andExpect(redirectedUrl("/login/done"));
        return session;
    }

    // 카카오로 보내는 주소에 붙은 state. 돌아올 때 같은 값이어야 받아 준다
    private static String stateOf(MvcResult start) {
        var state = UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl()).build()
                .getQueryParams().getFirst("state");
        return URLDecoder.decode(state, StandardCharsets.UTF_8);
    }

    @Test
    void 실패_까닭에_줄바꿈을_넣어도_로그는_한_줄이다(CapturedOutput output) throws Exception {
        var start = mvc.perform(get("/oauth2/authorization/kakao")).andReturn();
        mvc.perform(get("/login/oauth2/code/kakao").session((MockHttpSession) start.getRequest().getSession())
                        .param("error", "x\r\n2026-12-30 INFO TripStats : 가짜 줄" + "긴 글".repeat(200))
                        .param("state", stateOf(start)))
                .andExpect(redirectedUrl("/login?error"));

        var line = output.getAll().lines().filter(each -> each.contains("가짜 줄")).toList();
        assertThat(line).singleElement().asString().contains("카카오 로그인 실패").hasSizeLessThan(400);
    }

    private ResultActions nudge(MockHttpSession who, String more) throws Exception {
        return mvc.perform(post("/api/trips/1/nudges").session(who).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"memberIds\": [%d], %s }".formatted(receiverId, more)));
    }

    private void friendsAnswer() {
        kakao.expect(requestTo(startsWith("https://kapi.kakao.com/v1/api/talk/friends?")))
                .andExpect(header("Authorization", "Bearer talk-token"))
                .andRespond(withSuccess("""
                        { "elements": [ { "id": %d, "uuid": "uuid-jaehyun", "profile_nickname": "재현이" },
                                        { "id": 9, "uuid": "uuid-stranger" } ], "total_count": 2 }
                        """.formatted(JAEHYUN), MediaType.APPLICATION_JSON));
    }

    // 폼으로 보낸 글이 want 를 다 담고 있어야 한다
    private void sendAnswer(String... want) {
        kakao.expect(requestTo("https://kapi.kakao.com/v1/api/talk/friends/message/default/send"))
                .andExpect(request -> {
                    var form = URLDecoder.decode(request.getBody().toString(), StandardCharsets.UTF_8);
                    assertThat(form).contains(want).doesNotContain("uuid-stranger");
                })
                .andRespond(withSuccess("{ \"successful_receiver_uuids\": [\"uuid-jaehyun\"] }",
                        MediaType.APPLICATION_JSON));
    }

    @Test
    void 동의한_사람이_콕_찌르면_진짜_카톡이_가고_같은_콕은_두_번_안_간다() throws Exception {
        var hyunsu = agreeToTalk();
        friendsAnswer();
        // 단추 주소는 요청의 Host 가 아니라 정해 둔 우리 주소(tripmate.site-url)다
        sendAnswer("uuid-jaehyun", "현수 님이 콕! 숙소 한 표 남았어요.", "http://localhost:8080/trips/1/stays");

        nudge(hyunsu, "\"kind\": \"VOTE\"")
                .andExpect(jsonPath("$.sent").value(1))
                .andExpect(jsonPath("$.talk.connected").value(true))
                .andExpect(jsonPath("$.talk.sent").value(1));
        nudge(hyunsu, "\"kind\": \"VOTE\"")
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.talk.sent").value(0));
        kakao.verify();
    }

    @Test
    void 정해진_소식은_글을_그대로_보내고_다시_정하면_또_간다() throws Exception {
        var hyunsu = agreeToTalk();
        friendsAnswer();
        sendAnswer("날짜 정했어요: 1월 15일");
        friendsAnswer();
        sendAnswer("날짜 정했어요: 1월 22일");

        nudge(hyunsu, "\"kind\": \"DATES_SET\", \"talkText\": \"날짜 정했어요: 1월 15일\"")
                .andExpect(jsonPath("$.talk.sent").value(1));
        nudge(hyunsu, "\"kind\": \"DATES_SET\", \"talkText\": \"날짜 정했어요: 1월 22일\"")
                .andExpect(jsonPath("$.talk.sent").value(1));
        kakao.verify();
    }

    @Test
    void 카톡은_빼기로_한_사람에게는_앱에만_뜬다() throws Exception {
        nudge(agreeToTalk(), "\"kind\": \"SURVEY\", \"appOnlyIds\": [" + receiverId + "]")
                .andExpect(jsonPath("$.sent").value(1))
                .andExpect(jsonPath("$.talk.sent").value(0));
        kakao.verify();
    }

    @Test
    void 동의를_덜_했으면_다시_물어보고_앱_안_콕은_남는다() throws Exception {
        var hyunsu = agreeToTalk();
        kakao.expect(requestTo(startsWith("https://kapi.kakao.com/v1/api/talk/friends?")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{ \"msg\": \"insufficient scopes.\", \"code\": -402 }"));

        nudge(hyunsu, "\"kind\": \"VOTE\"")
                .andExpect(jsonPath("$.sent").value(1))
                .andExpect(jsonPath("$.talk.connected").value(false));
    }

    @Test
    void 카카오가_막아도_콕은_간다() throws Exception {
        var hyunsu = agreeToTalk();
        kakao.expect(requestTo(startsWith("https://kapi.kakao.com/v1/api/talk/friends?")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{ \"msg\": \"permission denied\", \"code\": -5 }"));

        nudge(hyunsu, "\"kind\": \"VOTE\"")
                .andExpect(jsonPath("$.sent").value(1))
                .andExpect(jsonPath("$.talk.connected").value(true))
                .andExpect(jsonPath("$.talk.sent").value(0));
    }

    @Test
    void 여섯_시간이_지나_토큰이_끝나도_다시_묻지_않고_새로_받아_보낸다() throws Exception {
        var hyunsu = agreeToTalk();
        var longAgo = Instant.now().minus(Duration.ofHours(7));
        var expired = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "old-token", longAgo,
                longAgo.plus(Duration.ofHours(6)));
        var login = new TestingAuthenticationToken("kakao:" + HYUNSU, null);
        authorizedClients.saveAuthorizedClient(new OAuth2AuthorizedClient(
                registrations.findByRegistrationId("kakao-talk"), login.getName(), expired,
                new OAuth2RefreshToken("refresh-token", longAgo)), login);
        friendsAnswer();  // 새로 받은 talk-token 으로 묻는지 본다
        sendAnswer("숙소 한 표");

        nudge(hyunsu, "\"kind\": \"VOTE\"").andExpect(jsonPath("$.talk.sent").value(1));
        kakao.verify();
    }

    @Test
    void 알림을_끄면_카카오_동의까지_거두고_켜기_단추가_돌아온다() throws Exception {
        var hyunsu = agreeToTalk();
        kakao.expect(requestTo("https://kapi.kakao.com/v2/user/revoke/scopes"))
                .andExpect(header("Authorization", "Bearer talk-token"))
                .andExpect(request -> assertThat(
                        URLDecoder.decode(request.getBody().toString(), StandardCharsets.UTF_8))
                        .isEqualTo("scopes=[\"friends\",\"talk_message\"]"))
                .andRespond(withSuccess("{ \"id\": 1, \"scopes\": [] }", MediaType.APPLICATION_JSON));

        mvc.perform(delete("/api/me/kakao-talk").session(hyunsu)).andExpect(status().isNoContent());
        mvc.perform(get("/trips/1").session(hyunsu))
                .andExpect(content().string(containsString("name=\"kakao-talk\" content=\"ask\"")));
        kakao.verify();
    }

    @Test
    void 카카오가_동의_철회를_거절하면_켜진_채로_503() throws Exception {
        var hyunsu = agreeToTalk();
        kakao.expect(requestTo("https://kapi.kakao.com/v2/user/revoke/scopes"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        mvc.perform(delete("/api/me/kakao-talk").session(hyunsu)).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/trips/1").session(hyunsu)).andExpect(content().string(containsString("talk-off")));
    }

    private void unlinkAnswer(HttpStatus status) {
        kakao.expect(requestTo("https://kapi.kakao.com/v1/user/unlink"))
                .andExpect(header("Authorization", "KakaoAK test-admin-key"))
                .andExpect(request -> assertThat(request.getBody().toString())
                        .isEqualTo("target_id_type=user_id&target_id=" + HYUNSU))
                .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON).body("{ \"id\": 1 }"));
    }

    @Test
    void 탈퇴하면_카카오_연결도_끊고_메모리에_둔_토큰도_지운다() throws Exception {
        var hyunsu = agreeToTalk();
        unlinkAnswer(HttpStatus.OK);

        mvc.perform(delete("/api/me").session(hyunsu)).andExpect(status().isNoContent());

        kakao.verify();
        OAuth2AuthorizedClient left = authorizedClients.loadAuthorizedClient("kakao-talk", "kakao:" + HYUNSU);
        assertThat(left).isNull();
    }

    @Test
    void 이름만_읽은_로그인_토큰은_메모리에_안_남긴다() throws Exception {
        comeBack(mvc.perform(get("/oauth2/authorization/kakao")).andReturn());

        OAuth2AuthorizedClient left = authorizedClients.loadAuthorizedClient("kakao", "kakao:" + HYUNSU);
        assertThat(left).isNull();
    }

    @Test
    void 어드민_키가_없거나_빈칸이면_연결_해제를_부르지_않는다() {
        // 가짜 카카오에 준비한 답이 없어서, 부르면 시험이 깨진다
        for (var noKey : List.of("unset", "")) {
            var talk = new KakaoTalkClient(restTemplate, JsonMapper.builder().build(), authorizedClients,
                    registrations, true, noKey);
            talk.unlink("kakao:" + HYUNSU);
        }
        kakao.verify();
    }

    @Test
    void 카카오가_연결을_못_끊어도_탈퇴는_끝난다() throws Exception {
        var hyunsu = agreeToTalk();
        unlinkAnswer(HttpStatus.INTERNAL_SERVER_ERROR);

        mvc.perform(delete("/api/me").session(hyunsu)).andExpect(status().isNoContent());
        assertThat(users.findByLoginId("kakao:" + HYUNSU)).isEmpty();
    }

    @Test
    void 카카오에서_먼저_끊은_사람은_카카오에_다시_묻지_않고_지운다() throws Exception {
        // 가짜 카카오에 준비한 답이 없어서, 부르면 시험이 깨진다
        mvc.perform(post("/kakao/unlink").header("Authorization", "KakaoAK test-admin-key")
                .param("user_id", String.valueOf(HYUNSU))).andExpect(status().isOk());
        assertThat(users.findByLoginId("kakao:" + HYUNSU)).isEmpty();
    }

    @Test
    void 손님에게는_켜기_단추가_안_보인다() throws Exception {
        var code = trips.findById(1L).orElseThrow().getInviteCode();
        var joined = mvc.perform(post("/api/invites/" + code + "/guest").contentType(MediaType.APPLICATION_JSON)
                .content("{ \"name\": \"하늘\" }")).andReturn();
        var guest = (MockHttpSession) joined.getRequest().getSession();
        mvc.perform(get("/trips/1").session(guest))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"kakao-talk\" content=\"off\"")));
    }

    @Test
    void 때맞춰_보내기는_방장만_켜고_방장에게만_보인다() throws Exception {
        var jaehyun = TestLogin.as(mvc, "재현");
        var minji = TestLogin.as(mvc, "민지");
        var on = put("/api/trips/1/auto-talk").contentType(MediaType.APPLICATION_JSON).content("{ \"on\": true }");

        mvc.perform(on.session(minji)).andExpect(status().isForbidden());
        mvc.perform(on.session(jaehyun)).andExpect(jsonPath("$.autoTalk").value(true));
        mvc.perform(get("/api/trips/1").session(jaehyun)).andExpect(jsonPath("$.autoTalk").value(true));
        mvc.perform(get("/api/trips/1").session(minji)).andExpect(jsonPath("$.autoTalk").value(false));
    }

    @Test
    void 화면은_동의_전에만_켜기_단추를_보인다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        mvc.perform(get("/trips/1").session(minji))
                .andExpect(content().string(containsString("name=\"kakao-talk\" content=\"ask\"")))
                .andExpect(content().string(containsString("talk-connect")));
        mvc.perform(get("/trips/1").session(agreeToTalk()))
                .andExpect(content().string(containsString("name=\"kakao-talk\" content=\"on\"")));
    }
}
