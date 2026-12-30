package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.Test;
import com.tripmate.repository.TripRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 미리 걷는 회비. 예시 방(id 1) 8명: 1 재현(방장), 2 민지, 3 도윤(총무로 정함), 4 서연, 5 하준, 6 지우, 7 예린, 8 시우.
// 1인 100,000 을 도윤에게 걷고, 도윤이 회비로 숙소 560,000 을 냈다 → 1인 몫 70,000, 낸 7명은 30,000 씩 돌려받는다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DuesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String[] OTHERS = {"재현", "민지", "서연", "하준", "지우", "예린", "시우"};

    @Autowired
    MockMvc mvc;
    @Autowired
    TripRepository tripRepository;

    private ResultActions setDues(String who, int amount, long collectorId) throws Exception {
        return mvc.perform(put("/api/trips/1/dues").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"amount\": " + amount + ", \"collectorId\": " + collectorId + " }"));
    }

    private ResultActions paid(String who, long memberId) throws Exception {
        return mvc.perform(put("/api/trips/1/dues/paid/" + memberId).session(TestLogin.as(mvc, who)));
    }

    private JsonNode board() throws Exception {
        return JSON.readTree(mvc.perform(get("/api/trips/1/settlement").session(TestLogin.as(mvc, "시우")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void 방장이_정하고_본인이나_총무가_냈어요를_누른다() throws Exception {
        setDues("민지", 100_000, 3).andExpect(status().isForbidden());
        setDues("재현", 100_000, 3).andExpect(status().isOk()).andExpect(jsonPath("$.dues.collectorName").value("도윤"));

        paid("민지", 2).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());                 // 두 번 눌러도 한 번
        paid("서연", 2).andExpect(status().isForbidden());          // 남의 것은 총무·방장만
        paid("도윤", 5).andExpect(status().isOk());                 // 총무가 받음 표시
        paid("도윤", 3).andExpect(status().isBadRequest());         // 총무 몫은 이미 총무에게

        var dues = board().get("dues");
        assertThat(dues.get("collected").asInt()).isEqualTo(200_000);
        assertThat(dues.get("paidIds").size()).isEqualTo(2);
        // 여행 전이라 걷는 중. 화면은 "돌려줄 줄" 대신 안내를 보인다
        assertThat(dues.get("pending").asBoolean()).isTrue();

        mvc.perform(delete("/api/trips/1/dues/paid/2").session(TestLogin.as(mvc, "민지"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.dues.paidIds.length()").value(1));
        // 총무를 바꾸는 건 방장이나 지금 총무
        setDues("도윤", 120_000, 3).andExpect(status().isOk()).andExpect(jsonPath("$.dues.amount").value(120_000));
    }

    @Test
    void 회비는_1_000원부터_정한다() throws Exception {
        setDues("재현", 999, 3).andExpect(status().isBadRequest());
        setDues("재현", 1_000, 3).andExpect(status().isOk());
    }

    @Test
    void 다녀오면_남은_회비를_총무가_나눠_돌려준다() throws Exception {
        tripRepository.findWithMembersById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        long[] ids = {1, 2, 4, 5, 6, 7, 8};
        for (var id : ids) paid("도윤", id).andExpect(status().isOk());
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "도윤"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"STAY\", \"memo\": \"회비로 숙소\", \"amount\": 560000 }"))
                .andExpect(status().isCreated());

        var settlement = board();
        assertThat(settlement.get("dues").get("pending").asBoolean()).isFalse();
        assertThat(settlement.get("total").asInt()).isEqualTo(560_000);   // 회비는 쓴 돈이 아니다
        var transfers = settlement.get("transfers");
        assertThat(transfers.size()).isEqualTo(7);
        for (var transfer : transfers) {
            assertThat(transfer.get("fromName").asString()).isEqualTo("도윤");
            assertThat(transfer.get("amount").asInt()).isEqualTo(30_000);
        }
        var receivers = transfers.findValues("toName").stream().map(JsonNode::asString).toList();
        assertThat(receivers).containsExactlyInAnyOrder(OTHERS);
    }

    // 숙소 560,000 은 도윤이 회비로, 고기 160,000 은 민지가 자기 돈으로 → 1인 90,000.
    // 회비 100,000 을 냈으니 민지는 170,000, 나머지 여섯은 10,000 씩. 모두 도윤에게서만 받는다
    @Test
    void 회비를_걷은_방은_모두_총무하고만_주고받고_총무는_한_번에_끝낸다() throws Exception {
        tripRepository.findWithMembersById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        long[] ids = {1, 2, 4, 5, 6, 7, 8};
        for (var id : ids) paid("도윤", id).andExpect(status().isOk());
        assertThat(board().get("transfers").size()).isZero();          // 쓴 돈을 아직 안 적었다

        spend("도윤", "STAY", 560_000);
        spend("민지", "FOOD", 160_000);

        var transfers = board().get("transfers");
        assertThat(transfers.size()).isEqualTo(7);
        for (var transfer : transfers) {
            assertThat(transfer.get("fromName").asString()).isEqualTo("도윤");
            var expected = transfer.get("toName").asString().equals("민지") ? 170_000 : 10_000;
            assertThat(transfer.get("amount").asInt()).isEqualTo(expected);
        }

        mvc.perform(post("/api/trips/1/payments/all").session(TestLogin.as(mvc, "도윤"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"sending\": true, \"total\": 230000 }"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.transfers.length()").value(0));
    }

    private void spend(String name, String kind, int amount) throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, name))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"" + kind + "\", \"amount\": " + amount + " }"))
                .andExpect(status().isCreated());
    }

    @Test
    void 오는_날이_빈_옛_방도_다녀오면_회비를_정산한다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        trip.updatePeriod(LocalDate.now().minusDays(1), null);
        setDues("재현", 100_000, 3).andExpect(status().isOk());

        assertThat(board().get("dues").get("pending").asBoolean()).isFalse();
        assertThat(trip.getEndDate()).isEqualTo(trip.getStartDate());
        // 끝난 방으로도 세어진다(1년 뒤 지우기, 진행 중인 방 수)
        assertThat(tripRepository.findIdsByEndDateBefore(LocalDate.now())).contains(1L);
    }

    @Test
    void 총무가_나가면_회비_설정만_지우고_낸_돈은_정산에_남는다() throws Exception {
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());
        mvc.perform(delete("/api/trips/1/members/3").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isNoContent());
        var settlement = board();
        assertThat(settlement.get("dues").isNull()).isTrue();
        // 민지가 낸 100,000 은 나간 도윤이 돌려줄 돈으로 남는다
        var fromDoyun = 0;
        for (var transfer : settlement.get("transfers")) {
            if (transfer.get("fromName").asString().startsWith("도윤")) fromDoyun += transfer.get("amount").asInt();
        }
        assertThat(fromDoyun).isEqualTo(100_000);
    }

    @Test
    void 회비를_걷어_둔_총무는_쓴_돈을_안_적었어도_떠난_뒤에는_못_나간다() throws Exception {
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());
        tripRepository.findWithMembersById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));

        // 쓴 돈이 없으면 보낼 줄이 비어 있다. 그래도 민지에게 돌려줄 10만 원을 들고 있다
        assertThat(board().get("transfers").size()).isZero();
        mvc.perform(delete("/api/trips/1/members/3").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/trips/1/members/2").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isNoContent());
    }

    @Test
    void 모자라서_더_걷으면_이미_낸_사람은_더_낼_돈만_남는다() throws Exception {
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());
        spend("도윤", "STAY", 840_000);
        assertThat(board().get("dues").get("spent").asInt()).isEqualTo(840_000);

        setDues("도윤", 105_000, 3).andExpect(jsonPath("$.dues.left.2").value(5_000))
                .andExpect(jsonPath("$.dues.left.4").value(105_000))
                .andExpect(jsonPath("$.dues.paidIds.length()").value(0));
        paid("민지", 2).andExpect(jsonPath("$.dues.collected").value(105_000))
                .andExpect(jsonPath("$.dues.paidIds[0]").value(2));

        // 되돌리기는 방금 누른 5,000 만
        mvc.perform(delete("/api/trips/1/dues/paid/2").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.dues.collected").value(100_000))
                .andExpect(jsonPath("$.dues.left.2").value(5_000));
    }

    @Test
    void 도중에_총무를_바꿔도_낸_사람은_다시_안_낸다() throws Exception {
        setDues("재현", 100_000, 1).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());
        paid("도윤", 3).andExpect(status().isOk());

        // 도윤이 새 총무가 되면 도윤이 낸 돈은 자기 몫이라 걷힌 돈에서 뺀다
        setDues("재현", 100_000, 3).andExpect(jsonPath("$.dues.paidIds[0]").value(2))
                .andExpect(jsonPath("$.dues.collected").value(100_000))
                .andExpect(jsonPath("$.dues.left.1").value(100_000));
    }

    @Test
    void 안_걷기로_하면_회비를_없애고_낸_사람이_있으면_막는다() throws Exception {
        setDues("재현", 100_000, 3).andExpect(status().isOk());
        paid("민지", 2).andExpect(status().isOk());
        removeDues("재현").andExpect(status().isConflict());
        mvc.perform(delete("/api/trips/1/dues/paid/2").session(TestLogin.as(mvc, "민지")));
        removeDues("서연").andExpect(status().isForbidden());
        removeDues("재현").andExpect(status().isOk()).andExpect(jsonPath("$.dues").isEmpty());
    }

    private ResultActions removeDues(String who) throws Exception {
        return mvc.perform(delete("/api/trips/1/dues").session(TestLogin.as(mvc, who)));
    }

    @Test
    void 총무_역할을_맡은_사람은_방장이_아니어도_회비를_정한다() throws Exception {
        setDues("민지", 100_000, 2).andExpect(status().isForbidden());
        // 역할 1 = 총무·일정. 방장이 민지를 앉힌다
        mvc.perform(patch("/api/trips/1/roles/assignments/2").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"roleId\": 1, \"version\": null }"))
                .andExpect(status().isOk());
        setDues("민지", 100_000, 2).andExpect(status().isOk()).andExpect(jsonPath("$.dues.collectorName").value("민지"));
    }
}
