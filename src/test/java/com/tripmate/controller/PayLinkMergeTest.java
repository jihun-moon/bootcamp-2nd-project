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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 송금 링크와 다른 브라우저로 다시 온 사람 합치기. 예시 방(id 1): 1 재현(방장), 2 민지, 3 도윤 ... 8명
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PayLinkMergeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // 손님 참여는 같은 IP 에서 한 시간 40번까지라 시험마다 다른 주소
    private static final AtomicInteger IP = new AtomicInteger(100);

    @Autowired
    MockMvc mvc;

    private ResultActions savePayLink(MockHttpSession who, long memberId, String link) throws Exception {
        return mvc.perform(put("/api/trips/1/members/" + memberId + "/pay-link").session(who)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"payLink\": \"" + link + "\" }"));
    }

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
    void 앞을_뗀_토스_링크도_받고_보내는_줄에_받는_사람_링크가_붙는다() throws Exception {
        var jaehyun = TestLogin.as(mvc, "재현");
        savePayLink(jaehyun, 1, "toss.me/jaehyun").andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].payLink").value("https://toss.me/jaehyun"));
        mvc.perform(post("/api/trips/1/expenses").session(jaehyun).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"STAY\", \"memo\": \"숙소\", \"amount\": 80000 }"))
                .andExpect(status().isCreated());

        var transfers = read(TestLogin.as(mvc, "민지"), "/api/trips/1/settlement").get("transfers");
        assertThat(transfers.size()).isPositive();
        for (var transfer : transfers) {
            assertThat(transfer.get("toId").asLong()).isEqualTo(1);
            assertThat(transfer.get("toPayLink").asString()).isEqualTo("https://toss.me/jaehyun");
        }
    }

    @Test
    void 토스아이디만_적거나_공유_글을_통째로_붙여도_링크만_남는다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        savePayLink(minji, 2, "minji_95").andExpect(status().isOk())
                .andExpect(jsonPath("$.members[1].payLink").value("https://toss.me/minji_95"));
        savePayLink(minji, 2, "토스로 송금받기 toss.me/minji 눌러서 보내 줘").andExpect(status().isOk())
                .andExpect(jsonPath("$.members[1].payLink").value("https://toss.me/minji"));
    }

    @Test
    void 토스_카카오페이가_아닌_주소는_400이고_남의_링크는_못_고친다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        savePayLink(minji, 2, "https://toss.me.evil.com/minji").andExpect(status().isBadRequest());
        savePayLink(minji, 2, "http://toss.me/minji").andExpect(status().isBadRequest());
        savePayLink(minji, 2, "https://toss.me/").andExpect(status().isBadRequest());
        savePayLink(minji, 2, "javascript:alert(1)").andExpect(status().isBadRequest());
        savePayLink(minji, 1, "https://toss.me/minji").andExpect(status().isForbidden());

        savePayLink(minji, 2, "https://qr.kakaopay.com/Ej8abc").andExpect(status().isOk());
        savePayLink(minji, 2, "toss.me.evil.com/minji").andExpect(status().isBadRequest());
        savePayLink(minji, 2, "토스 계좌 없음").andExpect(status().isBadRequest());
        savePayLink(minji, 2, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.members[1].payLink").doesNotExist());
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
}
