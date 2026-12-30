package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 다른 브라우저로 다시 온 사람 합치기. 예시 방(id 1): 1 재현(방장), 2 민지, 3 도윤 ... 8명
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberMergeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // 손님 참여는 같은 IP 에서 한 시간 40번까지라 시험마다 다른 주소
    private static final AtomicInteger IP = new AtomicInteger(100);

    @Autowired
    MockMvc mvc;

    private JsonNode read(MockHttpSession who, String url) throws Exception {
        var body = mvc.perform(get(url).session(who)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body);
    }

    // 손님으로 들어와 그 세션을 돌려준다
    private MockHttpSession guest(String name) throws Exception {
        var code = read(TestLogin.as(mvc, "재현"), "/api/trips/1").get("inviteCode").asString();
        var ip = "10.1.0." + IP.incrementAndGet();
        var result = mvc.perform(post("/api/invites/" + code + "/guest").with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"" + name + "\" }"))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private ResultActions merge(MockHttpSession who, long copyId, long intoId) throws Exception {
        return mvc.perform(post("/api/trips/1/members/" + copyId + "/merge").session(who)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"intoId\": " + intoId + " }"));
    }

    @Test
    void 방장이_같은_사람이라고_누르면_새_자리가_원래_손님_자리로_들어간다() throws Exception {
        var oldBrowser = guest("민재");
        var newBrowser = guest("민재");
        var originalId = read(oldBrowser, "/api/trips/1").get("meId").asLong();
        var copy = read(newBrowser, "/api/trips/1");
        var copyId = copy.get("meId").asLong();
        assertThat(copy.get("members").size()).isEqualTo(10);

        merge(TestLogin.as(mvc, "재현"), copyId, originalId).andExpect(status().isOk());

        var after = read(newBrowser, "/api/trips/1");
        assertThat(after.get("meId").asLong()).isEqualTo(originalId);
        assertThat(after.get("members").size()).isEqualTo(9);
        mvc.perform(get("/api/trips/1").session(oldBrowser)).andExpect(status().isNotFound());
    }

    @Test
    void 방장이_아니거나_카카오_계정_자리는_합칠_수_없다() throws Exception {
        var copyId = read(guest("민지"), "/api/trips/1").get("meId").asLong();

        merge(TestLogin.as(mvc, "도윤"), copyId, 2).andExpect(status().isForbidden());
        merge(TestLogin.as(mvc, "재현"), copyId, 2).andExpect(status().isConflict());
        merge(TestLogin.as(mvc, "재현"), 1, copyId).andExpect(status().isConflict());
        // 카카오 계정 자리(2 민지)를 손님 자리로 옮겨 진짜 손님을 몰래 밀어내지 못한다
        merge(TestLogin.as(mvc, "재현"), 2, copyId).andExpect(status().isConflict());
    }

    @Test
    void 합쳐서_비운_자리는_숙소_몫을_또_지지_않는다() throws Exception {
        var host = TestLogin.as(mvc, "재현");
        mvc.perform(put("/api/trips/1/rules").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"driverPaysFuel\": null, \"refundNoShow\": false, \"drinksSeparate\": null }"));
        var originalId = read(guest("민재"), "/api/trips/1").get("meId").asLong();
        var copyId = read(guest("민재"), "/api/trips/1").get("meId").asLong();
        merge(host, copyId, originalId).andExpect(status().isOk());

        // 8명 + 민재 하나 = 9명이 90,000 을 10,000 씩. 비운 자리까지 세면 9,000 이 된다
        mvc.perform(post("/api/trips/1/expenses").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"STAY\", \"amount\": 90000 }")).andExpect(status().isCreated());
        var transfers = read(host, "/api/trips/1/settlement").get("transfers");
        assertThat(transfers.size()).isEqualTo(8);
        for (var transfer : transfers) assertThat(transfer.get("amount").asInt()).isEqualTo(10_000);
    }

    @Test
    void 합치면_새_자리로_낸_돈과_회비가_원래_자리로_간다() throws Exception {
        var host = TestLogin.as(mvc, "재현");
        var originalId = read(guest("민재"), "/api/trips/1").get("meId").asLong();
        var newBrowser = guest("민재");
        var copyId = read(newBrowser, "/api/trips/1").get("meId").asLong();
        mvc.perform(put("/api/trips/1/dues").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"amount\": 50000, \"collectorId\": 1 }")).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/dues/paid/" + copyId).session(newBrowser)).andExpect(status().isOk());
        mvc.perform(post("/api/trips/1/expenses").session(newBrowser).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"amount\": 30000, \"sharerIds\": [2, " + copyId + "] }"))
                .andExpect(status().isCreated());

        merge(host, copyId, originalId).andExpect(status().isOk());

        var board = read(host, "/api/trips/1/settlement");
        assertThat(board.get("dues").get("paidIds").get(0).asLong()).isEqualTo(originalId);
        var line = board.get("lines").get(0);
        assertThat(line.get("payerId").asLong()).isEqualTo(originalId);
        assertThat(line.get("sharerIds").valueStream().map(JsonNode::asLong)).containsExactlyInAnyOrder(2L, originalId);
    }
}
