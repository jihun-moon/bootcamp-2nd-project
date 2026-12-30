package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 다녀와서 누가 누구에게 얼마. 예시 방(id 1) 8명: 1 재현(방장), 2 민지, 3 도윤, 4 서연 … 8 시우.
// 재현이 숙소 480,000, 민지가 기름값·톨비 64,000(운전), 도윤이 장보기 소주 16,000 을 냈다.
// 규칙 "운전자는 기름값 안 냄"이면: 숙소 60,000 + 장보기 2,000 은 모두, 기름값 9,142.9 는 민지 빼고 7명
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SettleTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    private ResultActions pay(String who, String body) throws Exception {
        return mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode board(String who) throws Exception {
        return JSON.readTree(mvc.perform(get("/api/trips/1/settlement").session(TestLogin.as(mvc, who)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    // 규칙은 방장 재현이 정한다
    private void setRules(String body) throws Exception {
        mvc.perform(put("/api/trips/1/rules").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 같은_사람이_낸_같은_금액은_한_번_물어보고_적는다() throws Exception {
        var meat = "{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }";
        pay("재현", meat).andExpect(status().isCreated());

        // 총무나 본인이 종류를 다르게 또 적어도 낸 사람과 금액이 같으면 그 줄을 돌려준다
        pay("재현", "{ \"kind\": \"OTHER\", \"amount\": 96000 }").andExpect(status().isConflict())
                .andExpect(jsonPath("$.payerName").value("재현")).andExpect(jsonPath("$.label").value("식비 · 고기"));
        assertThat(board("재현").path("total").asInt()).isEqualTo(96_000);

        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 95000 }").andExpect(status().isCreated());
        pay("민지", meat).andExpect(status().isCreated());
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 96000, \"sameOk\": true }").andExpect(status().isCreated());
    }

    @Test
    void 장보기에_적은_돈을_정산에_또_적으면_물어본다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/items/SOJU").session(TestLogin.as(mvc, "도윤"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": 16000 }")).andExpect(status().isOk());

        pay("도윤", "{ \"kind\": \"DRINK\", \"amount\": 16000 }").andExpect(status().isConflict())
                .andExpect(jsonPath("$.shopping").value(true));
    }

    private void story(Boolean driverPaysFuel) throws Exception {
        setRules("{ \"driverPaysFuel\": " + driverPaysFuel + ", \"refundNoShow\": null, \"drinksSeparate\": null }");
        pay("재현", "{ \"kind\": \"STAY\", \"memo\": \"숲속 독채\", \"amount\": 480000 }").andExpect(status().isCreated());
        pay("민지", "{ \"kind\": \"FUEL\", \"amount\": 64000 }").andExpect(status().isCreated());
        mvc.perform(put("/api/trips/1/shopping/items/SOJU").session(TestLogin.as(mvc, "도윤"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": 16000 }"));
    }

    @Test
    void 운전자를_빼고_나눈_기름값까지_보낼_줄이_나온다() throws Exception {
        story(false);
        var settlement = board("시우");
        assertThat(settlement.get("total").asInt()).isEqualTo(560_000);
        // 모두 나눈 숙소는 비우고, 한 명이 빠진 기름값만 "7명만"이라고 보인다
        assertThat(settlement.get("lines").get(0).get("sharedBy").isNull()).isTrue();
        assertThat(settlement.get("lines").get(1).get("sharedBy").asInt()).isEqualTo(7);

        var sent = new HashMap<String, Integer>();
        for (var transfer : settlement.get("transfers")) {
            var fromTo = transfer.get("fromName").asString() + "→" + transfer.get("toName").asString();
            sent.merge(fromTo, transfer.get("amount").asInt(), Integer::sum);
        }
        // 아무것도 안 낸 다섯은 재현에게 60,000 + 9,142.9 + 2,000 = 71,142.9 → 100원 올림 71,200
        for (var name : new String[]{"서연", "하준", "지우", "예린", "시우"}) {
            assertThat(sent.get(name + "→재현")).isEqualTo(71_200);
        }
        // 도윤은 몫 71,142.9 - 낸 16,000 = 55,142.9 를 재현(53,142.9 남음)과 민지(2,000)에게 나눠 보낸다
        assertThat(sent.get("도윤→재현")).isEqualTo(53_200);
        assertThat(sent.get("도윤→민지")).isEqualTo(2_000);
        assertThat(settlement.get("transfers").size()).isEqualTo(7);
    }

    @Test
    void 운전자도_기름값을_내는_규칙이면_8명이_똑같이() throws Exception {
        story(true);
        var settlement = board("시우");
        // 60,000 + 8,000 + 2,000 = 70,000
        for (var transfer : settlement.get("transfers")) {
            if (transfer.get("fromName").asString().equals("시우")) {
                assertThat(transfer.get("amount").asInt()).isEqualTo(70_000);
            }
        }
        for (var bal : settlement.get("balances")) {
            if (!bal.get("name").asString().equals("민지")) continue;
            // 낸 돈이 몫보다 6,000원 적다
            assertThat(bal.get("paid").asInt() - bal.get("share").asInt()).isEqualTo(-6_000);
        }
    }

    @Test
    void 남이_적은_돈은_못_지우고_낸_사람이나_방장은_지운다() throws Exception {
        var id = JSON.readTree(pay("민지", "{ \"kind\": \"OTHER\", \"memo\": \"휴게소\", \"amount\": 9000 }")
                .andReturn().getResponse().getContentAsString()).get("lines").get(0).get("id").asLong();
        mvc.perform(delete("/api/trips/1/expenses/" + id).session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/trips/1/expenses/" + id).session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void 금액이_0이거나_종류가_없으면_받지_않는다() throws Exception {
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 0 }").andExpect(status().isBadRequest());
        pay("민지", "{ \"amount\": 5000 }").andExpect(status().isBadRequest());
        mvc.perform(get("/api/trips/1/settlement").session(TestLogin.as(mvc, "모르는사람")))
                .andExpect(status().isNotFound());
    }

    @Test
    void 먼저_낸_사람이_나가도_그_돈은_남아_돌려받는다() throws Exception {
        // 나갔다고 그 사람이 낸 돈이 정산에서 사라지면 못 돌려받는다
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 70000 }");
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 14000 }");
        mvc.perform(delete("/api/trips/1/members/2").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isNoContent());
        var settlement = board("시우");
        assertThat(settlement.get("total").asInt()).isEqualTo(84_000);
        // 식비는 남은 7명이 12,000씩. 민지(나감)는 몫 0, 낸 70,000 을 돌려받는다
        var toMinji = 0;
        for (var transfer : settlement.get("transfers")) {
            if (transfer.get("toName").asString().equals("민지(나감)")) toMinji += transfer.get("amount").asInt();
        }
        assertThat(toMinji).isEqualTo(70_000);
        assertThat(settlement.get("balances").size()).isEqualTo(8);

        // 나간 민지에게 보낼 줄도 "보냈어요"로 끝낼 수 있다
        for (var transfer : settlement.get("transfers")) {
            if (transfer.get("toId").asInt() != 2) continue;
            markPaid("재현", transfer.get("fromId").asInt(), 2, transfer.get("amount").asInt())
                    .andExpect(status().isCreated());
            break;
        }
        assertThat(board("시우").get("payments").size()).isEqualTo(1);
    }

    @Test
    void 예약금_안_돌려줘요_규칙이면_나간_사람도_숙소_몫을_낸다() throws Exception {
        setRules("{ \"driverPaysFuel\": null, \"refundNoShow\": false, \"drinksSeparate\": null }");
        pay("재현", "{ \"kind\": \"STAY\", \"amount\": 80000 }");
        mvc.perform(delete("/api/trips/1/members/8").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isNoContent());
        var settlement = board("민지");
        var fromSiwoo = 0;
        for (var transfer : settlement.get("transfers")) {
            if (transfer.get("fromName").asString().equals("시우(나감)")) fromSiwoo += transfer.get("amount").asInt();
        }
        assertThat(fromSiwoo).isEqualTo(10_000);   // 8명 몫 10,000 을 그대로 진다
        assertThat(settlement.get("refundNoShow").asBoolean()).isFalse();
    }

    @Test
    void 예약금_돌려줘요_규칙이면_나간_사람_몫은_남은_사람이_나눈다() throws Exception {
        setRules("{ \"driverPaysFuel\": null, \"refundNoShow\": true, \"drinksSeparate\": null }");
        pay("재현", "{ \"kind\": \"STAY\", \"amount\": 70000 }");
        mvc.perform(delete("/api/trips/1/members/8").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isNoContent());
        for (var transfer : board("민지").get("transfers")) {
            assertThat(transfer.get("fromName").asString()).doesNotContain("시우");
            assertThat(transfer.get("amount").asInt()).isEqualTo(10_000);   // 남은 7명이 10,000씩
        }
    }

    private void drinkStory(boolean drinksSeparate) throws Exception {
        setRules("{ \"driverPaysFuel\": null, \"refundNoShow\": null, \"drinksSeparate\": " + drinksSeparate + " }");
        // 예린(7)은 본인이 끄고, 시우(8)는 방장이 대신 끈다
        mvc.perform(put("/api/trips/1/members/7/drinks").session(TestLogin.as(mvc, "예린"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"drinks\": false }")).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/members/8/drinks").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"drinks\": false }")).andExpect(status().isOk());
        pay("민지", "{ \"kind\": \"DRINK\", \"memo\": \"편의점 술\", \"amount\": 60000 }").andExpect(status().isCreated());
        mvc.perform(put("/api/trips/1/shopping/items/SOJU").session(TestLogin.as(mvc, "도윤"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": 12000 }"));
    }

    @Test
    void 술값은_마신_사람만_규칙이면_안_마신_사람은_안_낸다() throws Exception {
        drinkStory(true);
        var settlement = board("재현");
        assertThat(settlement.get("drinksSeparate").asBoolean()).isTrue();
        // 마신 6명이 60,000 + 12,000 을 나눈다 → 1인 12,000. 시우·예린은 0
        for (var bal : settlement.get("balances")) {
            var name = bal.get("name").asString();
            if (name.equals("시우") || name.equals("예린")) assertThat(bal.get("share").asInt()).isZero();
            if (name.equals("재현")) assertThat(bal.get("share").asInt()).isEqualTo(12_000);
        }
        for (var transfer : settlement.get("transfers")) {
            assertThat(transfer.get("fromName").asString()).isNotIn("시우", "예린");
        }
        // 장보기 술 양도 마시는 6명으로 센다(방장이 따로 정하지 않았으니)
        mvc.perform(get("/api/trips/1/shopping").session(TestLogin.as(mvc, "시우")))
                .andExpect(jsonPath("$.drinkers").value(6));
    }

    @Test
    void 규칙을_안_켰으면_술값도_모두_똑같이() throws Exception {
        drinkStory(false);
        for (var bal : board("재현").get("balances")) assertThat(bal.get("share").asInt()).isEqualTo(9_000);
    }

    @Test
    void 남의_술_표시는_방장만_바꾼다() throws Exception {
        mvc.perform(put("/api/trips/1/members/8/drinks").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"drinks\": false }"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 고른_사람끼리만_나누는_돈은_그_사람들만_낸다() throws Exception {
        // 재현·민지 커플 저녁 40,000 → 둘이 20,000씩. 나머지 여섯은 이 돈과 상관없다
        var dinner = "{ \"kind\": \"FOOD\", \"memo\": \"둘이 저녁\", \"amount\": 40000, \"sharerIds\": [1, 2] }";
        var settlement = JSON.readTree(pay("재현", dinner)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(settlement.get("lines").get(0).get("sharedBy").asInt()).isEqualTo(2);
        assertThat(settlement.get("lines").get(0).get("sharerIds")).hasSize(2);
        assertThat(settlement.get("transfers").size()).isEqualTo(1);
        var transfer = settlement.get("transfers").get(0);
        var line = transfer.get("fromName").asString() + "→" + transfer.get("toName").asString()
                + " " + transfer.get("amount").asInt();
        assertThat(line).isEqualTo("민지→재현 20000");
        for (var bal : settlement.get("balances")) {
            if (bal.get("name").asString().equals("시우")) assertThat(bal.get("share").asInt()).isZero();
        }
    }

    @Test
    void 방에_없는_사람은_나눌_사람으로_못_고른다() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 10000, \"sharerIds\": [1, 9999] }")
                .andExpect(status().isBadRequest());
    }

    private ResultActions markPaid(String who, int from, int to, int amount) throws Exception {
        return sendPayment(who, "{ \"fromId\": " + from + ", \"toId\": " + to + ", \"amount\": " + amount + " }");
    }

    private ResultActions sendPayment(String who, String body) throws Exception {
        return mvc.perform(post("/api/trips/1/payments").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 보냈어요_받았어요를_누르면_남은_줄에서_빠지고_되돌릴_수_있다() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 80000 }");
        assertThat(board("시우").get("transfers").size()).isEqualTo(7);

        markPaid("민지", 2, 1, 10000).andExpect(status().isCreated());                 // 보낸 사람이 "보냈어요"
        var settlement = JSON.readTree(markPaid("재현", 3, 1, 10000)                    // 받은 사람이 "받았어요"
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(settlement.get("transfers").size()).isEqualTo(5);
        assertThat(settlement.get("payments").size()).isEqualTo(2);
        for (var transfer : settlement.get("transfers")) {
            assertThat(transfer.get("fromName").asString()).isNotIn("민지", "도윤");
        }

        markPaid("시우", 4, 1, 10000).andExpect(status().isForbidden());                // 남의 줄은 못 누른다
        markPaid("재현", 1, 1, 10000).andExpect(status().isBadRequest());

        // 잘못 누른 것 되돌리기
        var paymentId = settlement.get("payments").get(0).get("id").asLong();
        mvc.perform(delete("/api/trips/1/payments/" + paymentId).session(TestLogin.as(mvc, "시우")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/trips/1/payments/" + paymentId).session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.transfers.length()").value(6));
    }

    @Test
    void 보낼_돈보다_크게_보냈다고_적지_못한다() throws Exception {
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 80000 }").andExpect(status().isCreated());

        // 받아 주면 나머지 일곱이 도윤에게 돈을 보내라는 줄이 생긴다
        markPaid("도윤", 3, 2, 100_000_000).andExpect(status().isConflict());
        markPaid("도윤", 3, 2, 10_000).andExpect(status().isCreated());
        assertThat(board("재현").get("transfers").size()).isEqualTo(6);
    }

    @Test
    void 다_보내면_남은_줄이_없다_100원_올림_자투리는_끝난_것으로() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 70000 }");   // 8명 → 8,750, 보낼 줄은 8,800
        // 화면처럼 하나를 누르면 새로 받은 금액으로 다음 줄을 누른다
        for (var i = 0; i < 7; i++) {
            var transfer = board("재현").get("transfers").get(0);
            markPaid("재현", transfer.get("fromId").asInt(), 1, transfer.get("amount").asInt())
                    .andExpect(status().isCreated());
        }
        assertThat(board("시우").get("transfers").size()).isZero();
    }

    @Test
    void 올려_보낸_자투리만큼_줄어든_줄은_보낸_사람만_본_금액대로_누른다() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 70000 }");
        var names = new String[]{"민지", "도윤", "서연", "하준", "지우", "예린"};
        for (var i = 0; i < names.length; i++) markPaid(names[i], i + 2, 1, 8_800).andExpect(status().isCreated());
        assertThat(board("시우").get("transfers").get(0).get("amount").asInt()).isLessThan(8_800);

        // 받는 사람에게도 자투리를 봐주면 "보냈어요"와 "받았어요"를 번갈아 눌러 남의 몫을 조금씩 지울 수 있다
        markPaid("재현", 8, 1, 8_800).andExpect(status().isConflict());
        markPaid("시우", 8, 1, 8_800).andExpect(status().isCreated());
    }

    @Test
    void 줄이_다시_짜여도_본_대로_보낸_돈은_적을_수_있고_두_번은_안_된다() throws Exception {
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 100000, \"sharerIds\": [3, 4] }");
        assertThat(leftToSend(3, 2)).isEqualTo(50_000);
        // 도윤이 민지에게 보내는 사이 재현이 돈을 적어서, 민지에게 2만 원·재현에게 3만 원으로 짝이 바뀌었다
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 60000, \"sharerIds\": [4, 5] }");
        assertThat(leftToSend(3, 2)).isEqualTo(20_000);

        markPaid("도윤", 3, 2, 50_000).andExpect(status().isCreated());
        markPaid("도윤", 3, 2, 50_000).andExpect(status().isConflict());
        var minji = board("재현").get("balances").get(1);
        assertThat(minji.get("paid").asInt() - minji.get("share").asInt()).isEqualTo(50_000);
    }

    @Test
    void 상대가_먼저_누른_송금은_돈이_더_적혀도_옛_화면으로_또_적지_못한다() throws Exception {
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 80000 }").andExpect(status().isCreated());
        markPaid("민지", 3, 2, 10_000).andExpect(status().isCreated());   // 받은 민지가 먼저 "받았어요"
        pay("민지", "{ \"kind\": \"OTHER\", \"amount\": 160000 }").andExpect(status().isCreated());
        assertThat(leftToSend(3, 2)).isEqualTo(20_000);

        // 도윤의 화면은 송금이 하나도 없던 때 것이다. 받아 주면 한 번 보낸 10,000원이 두 번 적힌다
        var seenBefore = "{ \"fromId\": 3, \"toId\": 2, \"amount\": 10000, \"lastPaymentId\": 0 }";
        sendPayment("도윤", seenBefore).andExpect(status().isConflict());
        assertThat(leftToSend(3, 2)).isEqualTo(20_000);

        var last = board("도윤").get("payments").get(0).get("id");
        var seenNow = "{ \"fromId\": 3, \"toId\": 2, \"amount\": 20000, \"lastPaymentId\": " + last + " }";
        sendPayment("도윤", seenNow).andExpect(status().isCreated());
    }

    @Test
    void 한_줄을_눌러도_남은_줄의_받을_사람은_그대로다() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 40000, \"sharerIds\": [3] }").andExpect(status().isCreated());
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 10000, \"sharerIds\": [4] }").andExpect(status().isCreated());
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 40000, \"sharerIds\": [4, 5] }").andExpect(status().isCreated());
        assertThat(leftToSend(3, 1)).isEqualTo(40_000);

        // 도윤이 누르면 재현이 받을 돈이 민지보다 적어진다. 그때마다 큰 금액끼리 다시 짝지으면
        // 화면을 보고 벌써 보낸 서연의 줄이 바뀐다
        for (var isPressed : new boolean[]{false, true}) {
            if (isPressed) markPaid("도윤", 3, 1, 40_000).andExpect(status().isCreated());
            assertThat(leftToSend(4, 1)).isEqualTo(10_000);
            assertThat(leftToSend(4, 2)).isEqualTo(20_000);
            assertThat(leftToSend(5, 2)).isEqualTo(20_000);
        }
    }

    // total 은 화면에서 본 합
    private ResultActions markAllPaid(String who, boolean sending, int total) throws Exception {
        return mvc.perform(post("/api/trips/1/payments/all").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"sending\": " + sending + ", \"total\": " + total + " }"));
    }

    @Test
    void 모두_받았어요는_내_줄만_한_번에_끝낸다() throws Exception {
        // 재현은 도윤 40,000·서연 30,000 을, 민지는 서연과 나머지 넷에게 10,000 씩을 받는다
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 80000 }").andExpect(status().isCreated());
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 60000, \"sharerIds\": [3, 4] }").andExpect(status().isCreated());
        assertThat(board("재현").get("transfers").size()).isEqualTo(7);

        var settlement = JSON.readTree(markAllPaid("재현", false, 70_000)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());

        assertThat(settlement.get("payments").size()).isEqualTo(2);
        assertThat(settlement.get("transfers").size()).isEqualTo(5);
        for (var transfer : settlement.get("transfers")) assertThat(transfer.get("toName").asString()).isEqualTo("민지");
    }

    @Test
    void 모두_받았어요를_두_번_누르거나_본_합이_바뀌었으면_하나도_안_적는다() throws Exception {
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 80000 }").andExpect(status().isCreated());
        markPaid("민지", 2, 1, 10_000).andExpect(status().isCreated());   // 내가 화면을 보는 사이 민지가 먼저 눌렀다

        markAllPaid("재현", false, 70_000).andExpect(status().isConflict());
        assertThat(board("재현").get("payments").size()).isEqualTo(1);
        markAllPaid("재현", false, 60_000).andExpect(status().isCreated());
        markAllPaid("재현", false, 60_000).andExpect(status().isConflict());
        assertThat(board("재현").get("payments").size()).isEqualTo(7);
    }

    // 화면에 뜬 "누가 누구에게" 줄의 금액. 줄이 없으면 0
    private int leftToSend(int fromId, int toId) throws Exception {
        for (var transfer : board("재현").get("transfers")) {
            var isThisLine = transfer.get("fromId").asInt() == fromId && transfer.get("toId").asInt() == toId;
            if (isThisLine) return transfer.get("amount").asInt();
        }
        return 0;
    }

    @Test
    void 두_사람에게_나눠_보내도_다_보내면_거꾸로_받을_줄이_안_생긴다() throws Exception {
        // 48,000 을 넷이 12,000 씩. 서연은 재현·민지 두 곳에 보내는데, 줄마다 따로 올리면 100원 넘게 더 보낸다
        var sharers = ", \"sharerIds\": [1, 2, 3, 4] }";
        pay("재현", "{ \"kind\": \"FOOD\", \"amount\": 27080" + sharers).andExpect(status().isCreated());
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 15040" + sharers).andExpect(status().isCreated());
        pay("도윤", "{ \"kind\": \"FOOD\", \"amount\": 1960" + sharers).andExpect(status().isCreated());
        pay("서연", "{ \"kind\": \"FOOD\", \"amount\": 3920" + sharers).andExpect(status().isCreated());

        for (var transfer : board("재현").get("transfers")) {
            var body = "{ \"fromId\": " + transfer.get("fromId") + ", \"toId\": " + transfer.get("toId")
                    + ", \"amount\": " + transfer.get("amount") + " }";
            mvc.perform(post("/api/trips/1/payments").session(TestLogin.as(mvc, "재현"))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is2xxSuccessful());
        }
        assertThat(board("재현").get("transfers").size()).isZero();
    }

    @Test
    void 무엇을_샀는지_같이_적어_둔다() throws Exception {
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 35000, \"detail\": \" 삼겹살 32,000 · 상추 3,000 \" }")
                .andExpect(status().isCreated());
        assertThat(board("도윤").get("lines").get(0).get("detail").asString()).isEqualTo("삼겹살 32,000 · 상추 3,000");
    }

    @Test
    void 렌트비는_고른_사람끼리만_나눈다() throws Exception {
        pay("민지", "{ \"kind\": \"RENT\", \"amount\": 90000, \"sharerIds\": [2, 3, 4] }")
                .andExpect(status().isCreated());
        var transfers = board("민지").get("transfers");
        assertThat(transfers.size()).isEqualTo(2);
        assertThat(transfers.get(0).get("amount").asInt()).isEqualTo(30_000);
    }
}
