package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.Member;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.service.GuestService;
import com.tripmate.service.GuestUpgraded;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 로그인 없이 이름만 쓰고 참여. 예시 방(id 1) 8명, 방장 재현
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class GuestTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // 같은 곳(IP)에서 한 시간 40번 제한이 시험끼리 섞이지 않게 시험마다 다른 주소
    private static final AtomicInteger IP = new AtomicInteger(10);

    @Autowired
    MockMvc mvc;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    AppUserRepository appUserRepository;

    private String inviteCode() throws Exception {
        var body = mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "재현")))
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("inviteCode").asString();
    }

    private MvcResult guest(String code, String name, String ip) throws Exception {
        return mvc.perform(post("/api/invites/" + code + "/guest").with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"" + name + "\" }")).andReturn();
    }

    private String newRoom(MockHttpSession host) throws Exception {
        var body = mvc.perform(post("/api/trips").session(host)
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"title\": \"둘째 방\" }"))
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("inviteCode").asString();
    }

    private String freshIp() {
        return "10.0.0." + IP.incrementAndGet();
    }

    @Test
    void 이름만_쓰면_방에_들어가_설문까지_하고_남의_방은_404() throws Exception {
        var result = guest(inviteCode(), "민재", freshIp());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var session = (MockHttpSession) result.getRequest().getSession();
        assertThat(result.getResponse().getCookie("tm_remember")).isNotNull();

        var trip = JSON.readTree(mvc.perform(get("/api/trips/1").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(trip.get("members").size()).isEqualTo(9);
        var meId = trip.get("meId").asLong();
        mvc.perform(put("/api/trips/1/members/" + meId + "/survey").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                          "departure": null, "mobilityLimited": false, "avoid": [] }""")).andExpect(status().isOk());
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.guest").value(true));

        // 다른 방(재현이 새로 만든 방)은 모른다
        var other = JSON.readTree(mvc.perform(post("/api/trips").session(TestLogin.as(mvc, "재현"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"title\": \"딴 방\" }"))
                .andReturn().getResponse().getContentAsString());
        mvc.perform(get("/api/trips/" + other.get("id").asLong()).session(session)).andExpect(status().isNotFound());
    }

    @Test
    void 손님은_방을_만들거나_방장이_될_수_없다() throws Exception {
        var result = guest(inviteCode(), "민재", freshIp());
        var session = (MockHttpSession) result.getRequest().getSession();
        mvc.perform(post("/api/trips").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"title\": \"내 방\" }"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/trips/1/next").session(session)).andExpect(status().isForbidden());
        var trip = mvc.perform(get("/api/trips/1").session(session)).andReturn().getResponse().getContentAsString();
        var guestId = JSON.readTree(trip).get("meId").asLong();
        mvc.perform(put("/api/trips/1/host").session(TestLogin.as(mvc, "재현")).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"memberId\": " + guestId + " }")).andExpect(status().isBadRequest());
    }

    @Test
    void 세션이_끝나도_기억_쿠키로_다시_나로_들어온다() throws Exception {
        var result = guest(inviteCode(), "예진", freshIp());
        Cookie remember = result.getResponse().getCookie("tm_remember");
        mvc.perform(get("/api/me").cookie(remember))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("예진"));
    }

    @Test
    void 같은_기억_쿠키로_요청이_한꺼번에_와도_다_나로_들어온다() throws Exception {
        var remember = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        var first = mvc.perform(get("/api/me").cookie(remember)).andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/me").cookie(remember)).andExpect(jsonPath("$.nickname").value("예진"));

        // 첫 요청이 받은 새 쿠키도 그대로 쓸 수 있다
        mvc.perform(get("/api/me").cookie(first.getResponse().getCookie("tm_remember")))
                .andExpect(jsonPath("$.nickname").value("예진"));
    }

    @Test
    void 로그아웃하면_방금_바뀐_옛_쿠키로도_못_들어온다() throws Exception {
        var remember = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        var returned = mvc.perform(get("/api/me").cookie(remember)).andExpect(status().isOk()).andReturn();
        mvc.perform(post("/api/logout").session((MockHttpSession) returned.getRequest().getSession()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me").cookie(remember)).andExpect(status().isUnauthorized());
    }

    @Test
    void 세션이_끝난_뒤_쿠키만_들고_로그아웃해도_그_쿠키로_다시_못_들어온다() throws Exception {
        var remember = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        mvc.perform(post("/api/logout").cookie(remember)).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").cookie(remember)).andExpect(status().isUnauthorized());

        // 쿠키가 없거나 엉터리여도 로그아웃은 된다
        mvc.perform(post("/api/logout")).andExpect(status().isNoContent());
        mvc.perform(post("/api/logout").cookie(new Cookie("tm_remember", "abc"))).andExpect(status().isNoContent());
    }

    @Test
    void 카카오_로그인을_취소해도_손님_자리는_기억한다() throws Exception {
        var remember = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        var canceled = mvc.perform(get("/login/oauth2/code/kakao").cookie(remember)
                .param("error", "access_denied").param("state", "x")).andReturn().getResponse();

        // 지우라는 쿠키(수명 0)를 안 보내고, 들고 있던 쿠키로 그대로 들어온다
        var changed = canceled.getCookie("tm_remember");
        assertThat(changed == null || changed.getMaxAge() > 0).isTrue();
        mvc.perform(get("/api/me").cookie(remember)).andExpect(jsonPath("$.nickname").value("예진"));
    }

    @Test
    void 두_번_전에_쓴_쿠키가_오면_도둑맞은_것으로_보고_모두_끊는다() throws Exception {
        var stolen = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        var second = rememberAgain(stolen);
        var third = rememberAgain(second);
        mvc.perform(get("/api/me").cookie(stolen)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").cookie(third)).andExpect(status().isUnauthorized());
    }

    @Test
    void 새_쿠키가_든_답을_못_받은_휴대폰이_다시_부르면_그_쿠키를_또_준다() throws Exception {
        var old = guest(inviteCode(), "예진", freshIp()).getResponse().getCookie("tm_remember");
        var lost = rememberAgain(old);
        assertThat(rememberAgain(old).getValue()).isEqualTo(lost.getValue());
    }

    private Cookie rememberAgain(Cookie cookie) throws Exception {
        return mvc.perform(get("/api/me").cookie(cookie)).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("tm_remember");
    }

    @Test
    void 같은_이름은_구분해_붙이고_카카오로_로그인하면_손님_자리가_옮겨진다() throws Exception {
        var result = guest(inviteCode(), "민지", freshIp());   // 예시 방에 민지가 이미 있다
        var session = (MockHttpSession) result.getRequest().getSession();
        mvc.perform(get("/api/trips/1").session(session)).andExpect(jsonPath("$.members[8].name").value("민지(2)"));
        var guestLoginId = (String) session.getAttribute(GuestService.GUEST_SESSION_KEY);

        TestLogin.as(mvc, "카카오민지");   // 카카오 계정(test:카카오민지)을 만든다
        events.publishEvent(new GuestUpgraded(guestLoginId, "test:카카오민지"));
        mvc.perform(get("/api/me/trips").session(TestLogin.as(mvc, "카카오민지"))).andExpect(jsonPath("$[0].id").value(1));
        assertThat(appUserRepository.findByLoginId(guestLoginId)).isPresent();
    }

    // 화면에서는 모두 똑같은 "민지"로 보인다: 폭 없는 빈칸, 붙임 빈칸, 가운데 낀 글자, 자모로 푼 한글, 한글 채움 글자
    @ParameterizedTest
    @ValueSource(strings = {"민지\u200b", "민지\u00a0", "민\u2060지", "\u1106\u1175\u11ab\u110c\u1175", "민지\u3164"})
    void 안_보이는_글자를_끼워_남과_똑같은_이름으로_들어오지_못한다(String name) throws Exception {
        assertThat(nameAfterJoin(name)).isEqualTo(Member.cleanName(name) + "(2)");
    }

    @Test
    void 뒤집는_글자는_빼고_안_보이는_이름은_친구라고_부른다() throws Exception {
        assertThat(nameAfterJoin("\u202e지민")).isEqualTo("지민");
        assertThat(nameAfterJoin("\u3164")).isEqualTo("친구");
        assertThat(nameAfterJoin("\u200b\u2800")).isEqualTo("친구(2)");
        assertThat(nameAfterJoin("예진👩\u200d💻")).isEqualTo("예진👩\u200d💻");
    }

    // 예시 방(8명)에 들어가 붙은 내 이름
    private String nameAfterJoin(String name) throws Exception {
        var session = (MockHttpSession) guest(inviteCode(), name, freshIp()).getRequest().getSession();
        var trip = JSON.readTree(mvc.perform(get("/api/trips/1").session(session)).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
        return trip.path("members").get(trip.path("members").size() - 1).path("name").asString();
    }

    @Test
    void 길이에_걸린_글은_로그에_남기지_않는다(CapturedOutput output) throws Exception {
        assertThat(guest(inviteCode(), "문 비밀번호 1234 ".repeat(3), freshIp()).getResponse().getStatus()).isEqualTo(400);
        assertThat(output).doesNotContain("문 비밀번호");
    }

    @Test
    void 잘못된_이름_틀린_코드_form_전송은_막는다() throws Exception {
        var code = inviteCode();
        assertThat(guest(code, " ", freshIp()).getResponse().getStatus()).isEqualTo(400);
        assertThat(guest(code, "가".repeat(21), freshIp()).getResponse().getStatus()).isEqualTo(400);
        assertThat(guest("없는코드", "민재", freshIp()).getResponse().getStatus()).isEqualTo(404);
        mvc.perform(post("/api/invites/" + code + "/guest")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("name", "민재"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void 같은_곳에서_한_시간_41번째는_429() throws Exception {
        // 통신사 데이터는 여럿이 한 IP 를 나눠 쓴다. 한 방(30명 상한)을 꽉 채우고 다른 방까지 40번은 들어오고 41번째에 막힌다
        var ip = freshIp();
        var first = inviteCode();
        for (var i = 0; i < 30; i++) assertThat(guest(first, "손님" + i, ip).getResponse().getStatus()).isEqualTo(200);
        var second = newRoom(TestLogin.as(mvc, "재현"));
        for (var i = 30; i < 40; i++) assertThat(guest(second, "손님" + i, ip).getResponse().getStatus()).isEqualTo(200);
        assertThat(guest(second, "손님40", ip).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void 앞단_프록시_뒤에서는_X_Real_IP_로_같은_곳인지_센다() throws Exception {
        // 우리 서버가 보는 주소는 Railway 앞단 것이라 요청마다 다를 수 있다
        for (int i = 0; i < 40; i++) assertThat(guestBehindProxy("203.0.113.9")).isEqualTo(404);
        assertThat(guestBehindProxy("203.0.113.9")).isEqualTo(429);
        assertThat(guestBehindProxy("203.0.113.10")).isEqualTo(404);
    }

    private int guestBehindProxy(String realIp) throws Exception {
        var proxyIp = freshIp();
        return mvc.perform(post("/api/invites/없는코드/guest").header("X-Real-IP", realIp).with(request -> {
                    request.setRemoteAddr(proxyIp);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"장난\" }"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void 로그인_전에_보낸_너무_큰_요청은_읽다가_멈춘다() throws Exception {
        // 이름은 멀쩡하고 앞 빈칸만 400만 자다. 이름 길이 검사가 아니라 크기 제한이 막는지 본다
        var body = " ".repeat(4_000_000) + "{ \"name\": \"민재\" }";
        mvc.perform(post("/api/invites/" + inviteCode() + "/guest")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }

    @Test
    void 없는_초대_코드를_아무리_넣어도_다른_방_손님은_들어온다() throws Exception {
        // 서버 전체 한도(3,000번)를 넘게 넣는다. IP 하나는 40번에서 막히니 30번마다 바꾼다
        for (var i = 0; i < 3_010; i++) guest("없는코드", "장난", "10.9.0." + i / 30);
        assertThat(guest(inviteCode(), "민재", freshIp()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void 한_사람이_방을_여러_개_만들어_채워도_남의_방_손님은_들어온다() throws Exception {
        var host = TestLogin.as(mvc, "방부자");
        for (var room = 0; room < 5; room++) {
            var code = newRoom(host);
            for (var i = 0; i < 30; i++) {
                assertThat(guest(code, "손님" + i, "10.8." + room + "." + i).getResponse().getStatus()).isEqualTo(200);
            }
        }
        assertThat(guest(newRoom(host), "하나 더", freshIp()).getResponse().getStatus()).isEqualTo(429);
        assertThat(guest(inviteCode(), "민재", freshIp()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void 한_방_손님은_30명까지() throws Exception {
        var code = inviteCode();
        for (var i = 0; i < 30; i++) {
            assertThat(guest(code, "손님" + i, freshIp()).getResponse().getStatus()).isEqualTo(200);
        }
        assertThat(guest(code, "서른한번째", freshIp()).getResponse().getStatus()).isEqualTo(429);
        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "재현"))).andExpect(jsonPath("$.members", hasSize(38)));
    }

    @Test
    void 기억_쿠키로_돌아온_손님도_카카오로_로그인하면_자리가_옮겨지게_세션에_남는다() throws Exception {
        var joined = guest(inviteCode(), "예진", freshIp());
        var loginId = joined.getRequest().getSession().getAttribute(GuestService.GUEST_SESSION_KEY);
        var returned = mvc.perform(get("/api/me").cookie(joined.getResponse().getCookie("tm_remember")))
                .andExpect(status().isOk()).andReturn();
        assertThat(returned.getRequest().getSession().getAttribute(GuestService.GUEST_SESSION_KEY)).isEqualTo(loginId);
    }

    @Test
    void 세션이_끝난_손님이_카카오_단추부터_눌러도_자리가_옮겨지게_세션에_남는다() throws Exception {
        var joined = guest(inviteCode(), "예진", freshIp());
        var loginId = joined.getRequest().getSession().getAttribute(GuestService.GUEST_SESSION_KEY);
        var toKakao = mvc.perform(get("/oauth2/authorization/kakao")
                .cookie(joined.getResponse().getCookie("tm_remember"))).andExpect(status().isFound()).andReturn();
        assertThat(toKakao.getRequest().getSession().getAttribute(GuestService.GUEST_SESSION_KEY)).isEqualTo(loginId);
    }

    @Test
    void 카카오_계정이_이미_방에_있으면_손님으로_낸_돈도_그_자리로_간다() throws Exception {
        var session = (MockHttpSession) guest(inviteCode(), "민지폰", freshIp()).getRequest().getSession();
        mvc.perform(post("/api/trips/1/expenses").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"amount\": 30000 }")).andExpect(status().isCreated());

        var guestLoginId = (String) session.getAttribute(GuestService.GUEST_SESSION_KEY);
        events.publishEvent(new GuestUpgraded(guestLoginId, "test:민지"));

        mvc.perform(get("/api/trips/1/settlement").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.lines[0].payerId").value(2));
    }

    @Test
    void 방장이_뺀_계정은_손님으로_들어와_카카오로_로그인해도_못_돌아온다() throws Exception {
        mvc.perform(delete("/api/trips/1/members/2").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isNoContent());
        var session = (MockHttpSession) guest(inviteCode(), "몰래", freshIp()).getRequest().getSession();
        var guestLoginId = (String) session.getAttribute(GuestService.GUEST_SESSION_KEY);

        events.publishEvent(new GuestUpgraded(guestLoginId, "test:민지"));

        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "민지"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/trips/1").session(TestLogin.as(mvc, "재현"))).andExpect(jsonPath("$.members", hasSize(7)));
    }
}
