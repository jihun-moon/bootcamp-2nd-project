package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.AppUser;
import com.tripmate.entity.Assignment;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1). 참여자 id 는 TestLogin 주석 순서, 역할 id 는 RoleKind 순서대로 1 총무, 2 운전, 3 장보기, 4 바베큐, 5 DJ, 6 기록
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RoleControllerTest {

    private static final List<String> NAMES = List.of("재현", "민지", "도윤", "서연", "하준", "지우", "예린", "시우");

    @Autowired
    MockMvc mvc;
    @Autowired
    TripRepository tripRepository;
    @Autowired
    AppUserRepository appUserRepository;

    MockHttpSession host;
    MockHttpSession minji;

    @BeforeEach
    void login() throws Exception {
        host = TestLogin.as(mvc, "재현");
        minji = TestLogin.as(mvc, "민지");
    }

    // 거의 모두 활동 BOTH·이동 제약 없음이라 계획과 차만 받는다
    private void survey(int memberId, String planning, boolean hasCar) throws Exception {
        var body = """
                { "activity": "BOTH", "planning": "%s", "hasCar": %s, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": [] }
                """.formatted(planning, hasCar);
        survey(memberId, body);
    }

    private void survey(int memberId, String body) throws Exception {
        var session = TestLogin.as(mvc, NAMES.get(memberId - 1));
        mvc.perform(put("/api/trips/1/members/" + memberId + "/survey").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private ResultActions recommend(MockHttpSession session) throws Exception {
        return mvc.perform(post("/api/trips/1/roles/recommend").session(session));
    }

    @Test
    void 설문대로_역할을_나눈다() throws Exception {
        survey(1, "PLANNER", false);
        survey(3, "SPONTANEOUS", true);
        survey(5, "SPONTANEOUS", true);
        survey(7, """
                { "activity": "INDOOR", "planning": "SPONTANEOUS", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": true, "avoid": [] }
                """);

        recommend(host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments", hasSize(8)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)].memberId").value(hasItem(1)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)].memberId", containsInAnyOrder(3, 5)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 7)].roleId").value(hasItem(4)))
                .andExpect(content().string(not(containsString("이동"))));
    }

    @Test
    void 하고_싶다고_고른_사람이_계획형보다_먼저_총무가_된다() throws Exception {
        survey(1, "PLANNER", false);
        survey(3, """
                { "activity": "BOTH", "planning": "SPONTANEOUS", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": [], "want": ["MONEY"] }
                """);

        recommend(host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)].memberId").value(hasItem(3)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 3)].reasons[*]", hasItem("하고 싶다고 해서")));
    }

    @Test
    void 마지막_사람이_설문을_끝내면_역할이_저절로_정해진다() throws Exception {
        for (var id = 1; id <= 7; id++) survey(id, "OUTLINE", id <= 2);
        // 한 명이 늦어도 답한 일곱은 이미 역할이 있다
        mvc.perform(get("/api/trips/1/roles").session(minji)).andExpect(jsonPath("$.assignments", hasSize(7)));

        survey(8, "OUTLINE", false);
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments", hasSize(8)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)].memberId", containsInAnyOrder(1, 2)));
    }

    @Test
    void 방장이_미배정으로_빼_둔_사람은_남이_설문을_고쳐도_그대로다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, "OUTLINE", id <= 2);
        for (var id = 1; id <= 8; id++) move(host, id, null, versionOf(id)).andExpect(status().isOk());

        survey(3, "PLANNER", false);
        mvc.perform(get("/api/trips/1/roles").session(minji)).andExpect(jsonPath("$.assignments", hasSize(0)));
    }

    @Test
    void 손으로_옮긴_카드는_두고_나머지만_저절로_나눈다() throws Exception {
        move(2, 5, null).andExpect(status().isOk());
        for (var id = 1; id <= 8; id++) survey(id, "OUTLINE", id == 2);
        // 차 있는 민지를 DJ 로 옮겨 운전 둘은 비고 나머지 여섯 자리만 찬다
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments", hasSize(6)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)].roleId").value(hasItem(5)));
    }

    @Test
    void 혼자_답했을_때는_아직_나누지_않는다() throws Exception {
        survey(1, "PLANNER", false);
        mvc.perform(get("/api/trips/1/roles").session(minji)).andExpect(jsonPath("$.assignments", hasSize(0)));
        survey(2, "OUTLINE", false);
        mvc.perform(get("/api/trips/1/roles").session(minji)).andExpect(jsonPath("$.assignments", hasSize(2)));
    }

    @Test
    void 차를_못_가져가게_됐다고_고치면_운전에서_저절로_빠진다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, "OUTLINE", id <= 2);
        survey(2, "OUTLINE", false);
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments", hasSize(7)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)].memberId", contains(1)));
    }

    @Test
    void 답을_고쳐서_남의_총무_자리를_가져가지_못한다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, id == 1 ? "PLANNER" : "SPONTANEOUS", false);
        survey(3, """
                { "activity": "BOTH", "planning": "PLANNER", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": [], "want": ["MONEY"] }
                """);
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)].memberId", contains(1)));
    }

    @Test
    void 점수가_같으면_남이_답해도_내_역할은_그대로다() throws Exception {
        for (var id = 1; id <= 4; id++) survey(id, "OUTLINE", false);
        var before = roleIds();
        survey(5, "OUTLINE", false);
        assertThat(roleIds()).containsAllEntriesOf(before);
    }

    // 야외파는 기록 담당에도 맞아서, 새로 온 차가 그 자리로 밀어내기 쉽다
    private static final String OUTDOOR_DRIVER = """
            { "activity": "OUTDOOR", "planning": "SPONTANEOUS", "hasCar": true, "separateDeparture": false,
              "mobilityLimited": false, "avoid": [] }
            """;
    private static final String WANTS_TO_DRIVE = """
            { "activity": "BOTH", "planning": "SPONTANEOUS", "hasCar": true, "separateDeparture": false,
              "mobilityLimited": false, "avoid": [], "want": ["DRIVING"] }
            """;

    // 재현 총무, 민지 장보기, 도윤·하준 운전
    private void surveyTwoDrivers() throws Exception {
        survey(1, "PLANNER", false);
        survey(2, "SPONTANEOUS", false);
        survey(3, OUTDOOR_DRIVER);
        survey(5, OUTDOOR_DRIVER);
        expectDrivers(3, 5);
    }

    private ResultActions expectDrivers(Integer... memberIds) throws Exception {
        return mvc.perform(get("/api/trips/1/roles").session(host))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)].memberId", containsInAnyOrder(memberIds)));
    }

    @Test
    void 차_있는_친구가_늦게_답해도_운전하던_사람은_그대로다() throws Exception {
        surveyTwoDrivers();

        survey(7, "SPONTANEOUS", true);
        expectDrivers(3, 5);

        survey(8, WANTS_TO_DRIVE);
        expectDrivers(3, 5);
    }

    @Test
    void 남이_답을_고쳐_운전하고_싶다고_해도_운전하던_사람은_그대로다() throws Exception {
        surveyTwoDrivers();
        survey(7, "SPONTANEOUS", false);

        survey(7, WANTS_TO_DRIVE);
        expectDrivers(3, 5);
    }

    @Test
    void 운전은_쉬겠다는_사람만_차가_있으면_운전_자리를_비워_둔다() throws Exception {
        survey(1, "PLANNER", false);
        survey(2, "SPONTANEOUS", false);
        survey(3, """
                { "activity": "BOTH", "planning": "SPONTANEOUS", "hasCar": true, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": ["DRIVING"] }
                """);
        expectDrivers();

        survey(5, "SPONTANEOUS", true);
        expectDrivers(5);
    }

    @Test
    void 방장이_다시_추천받으면_운전도_처음부터_다시_고른다() throws Exception {
        surveyTwoDrivers();
        survey(7, WANTS_TO_DRIVE);
        survey(8, WANTS_TO_DRIVE);

        recommend(host).andExpect(status().isOk());
        expectDrivers(7, 8);
    }

    @Test
    void 총무가_나가고_운전하던_둘만_남으면_한_명은_총무가_된다() throws Exception {
        surveyTwoDrivers();

        mvc.perform(delete("/api/trips/1/members/1").session(host)).andExpect(status().is2xxSuccessful());

        mvc.perform(get("/api/trips/1/roles").session(TestLogin.as(mvc, "도윤")))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)]", hasSize(1)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)]", hasSize(1)));
    }

    @Test
    void 총무가_나가면_남은_사람이_저절로_총무가_된다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, id == 3 ? "PLANNER" : "OUTLINE", false);
        mvc.perform(delete("/api/trips/1/members/3").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments", hasSize(6)))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)]", hasSize(1)));
    }

    @Test
    void 자리보다_사람이_많으면_남는_사람은_역할이_없다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, "OUTLINE", false);
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments", hasSize(6)))
                .andExpect(jsonPath("$.roles", hasSize(6)));
    }

    @Test
    void 돈을_적기_시작했으면_늦게_답한_사람이_총무를_가져가지_않는다() throws Exception {
        for (var id = 1; id <= 7; id++) survey(id, id == 1 ? "PLANNER" : "SPONTANEOUS", false);
        mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 30000 }"))
                .andExpect(status().isCreated());
        survey(8, """
                { "activity": "BOTH", "planning": "PLANNER", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": [], "want": ["MONEY"] }
                """);
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)].memberId", contains(1)));
    }

    @Test
    void 총무가_없는_방은_돈을_적은_뒤에_설문만으로_총무가_되지_않는다() throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 30000 }"))
                .andExpect(status().isCreated());
        for (var id = 1; id <= 3; id++) survey(id, "PLANNER", false);

        assertThat(roleIds()).hasSize(3).doesNotContainValue(1);
    }

    @Test
    void 방장이_비워_둔_총무_자리는_답을_다시_내도_비어_있다() throws Exception {
        for (var id = 1; id <= 8; id++) survey(id, id == 1 ? "PLANNER" : "OUTLINE", false);
        move(host, 1, null, versionOf(1)).andExpect(status().isOk());

        survey(3, "PLANNER", false);
        assertThat(roleIds()).doesNotContainValue(1);
    }

    @Test
    void 손님은_설문만으로_총무가_되지_않고_방장이_앉힐_수는_있다() throws Exception {
        survey(1, "SPONTANEOUS", false);
        survey(3, "PLANNER", false);
        // 도윤이 카카오 없이 이름만 넣고 들어온 사람이라면
        var doyun = tripRepository.findWithMembersById(1L).orElseThrow().getMembers().get(2);
        doyun.reassign(appUserRepository.save(AppUser.guest("도윤")));

        recommend(host).andExpect(status().isOk());
        assertThat(roleIds().get(3)).isNotEqualTo(1);
        move(host, 3, 1, versionOf(3)).andExpect(status().isOk());
    }

    @Test
    void 돈_관리를_쉬겠다는_사람과_손님뿐이면_총무를_비워_둔다() throws Exception {
        var noMoney = """
                { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": ["MONEY"] }
                """;
        for (var id = 1; id <= 8; id++) survey(id, noMoney);
        survey(3, "PLANNER", false);
        var doyun = tripRepository.findWithMembersById(1L).orElseThrow().getMembers().get(2);
        doyun.reassign(appUserRepository.save(AppUser.guest("도윤")));

        recommend(host).andExpect(status().isOk());
        assertThat(roleIds()).doesNotContainValue(1);

        // 손님이 없으면 고를 사람이 그 사람들뿐이라 앉힌다
        doyun.reassign(appUserRepository.findByLoginId("test:도윤").orElseThrow());
        survey(3, noMoney);
        recommend(host).andExpect(status().isOk());
        assertThat(roleIds()).containsValue(1);
    }

    @Test
    void 나간_사람에게는_역할을_못_준다() throws Exception {
        mvc.perform(delete("/api/trips/1/members/3").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isNoContent());

        move(host, 3, 4, null).andExpect(status().isNotFound());
    }

    @Test
    void 다녀온_뒤에는_방장만_역할을_바꾼다() throws Exception {
        tripRepository.findById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));

        move(minji, 2, 2, null).andExpect(status().isForbidden());
        swap(minji, 2, 3).andExpect(status().isForbidden());
        move(host, 2, 2, null).andExpect(status().isOk());
    }

    @Test
    void 다녀온_뒤에_늦게_답해도_역할은_그대로다() throws Exception {
        for (var id = 1; id <= 7; id++) survey(id, "OUTLINE", id == 1);
        var before = roleIds();
        tripRepository.findById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));
        survey(8, "OUTLINE", true);
        assertThat(roleIds()).isEqualTo(before);
    }

    private Integer versionOf(int memberId) throws Exception {
        for (var card : assignments()) {
            if (card.get("memberId").asInt() == memberId) return card.get("version").asInt();
        }
        return null;
    }

    private JsonNode assignments() throws Exception {
        var board = mvc.perform(get("/api/trips/1/roles").session(minji))
                .andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(board).get("assignments");
    }

    // 참여자 id -> 역할 id
    private Map<Integer, Integer> roleIds() throws Exception {
        var roleIds = new HashMap<Integer, Integer>();
        for (var card : assignments()) {
            roleIds.put(card.get("memberId").asInt(), card.get("roleId").asInt());
        }
        return roleIds;
    }

    @Test
    void 추천은_방장만_한다() throws Exception {
        recommend(minji).andExpect(status().isForbidden());
    }

    @Test
    void 차_있는_사람이_없으면_운전은_비워_둔다() throws Exception {
        recommend(host)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.roleId == 2)]", hasSize(0)));
    }

    @Test
    void 다시_추천하면_이전_배정을_갈아끼운다() throws Exception {
        recommend(host);
        recommend(host).andExpect(status().isOk());

        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.roles", hasSize(6)))
                .andExpect(jsonPath("$.assignments", hasSize(6)));
    }

    private ResultActions move(int memberId, Integer roleId, Integer version) throws Exception {
        return move(minji, memberId, roleId, version);
    }

    private ResultActions move(MockHttpSession who, int memberId, Integer roleId, Integer version) throws Exception {
        var body = "{ \"roleId\": %s, \"version\": %s }".formatted(roleId, version);
        return mvc.perform(patch("/api/trips/1/roles/assignments/" + memberId).session(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 카드를_옮기면_version_이_오른다() throws Exception {
        move(2, 4, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)].version").value(hasItem(0)));
        move(2, 5, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)].roleId").value(hasItem(5)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)].version").value(hasItem(1)));
    }

    @Test
    void 예전에_저장된_이동_사정_근거는_내주지_않는다() {
        var saved = new Assignment(null, null, List.of("숙소에서 쉬는 편 +2", "이동 적은 역할 우선 +2"));
        assertThat(saved.getReasons()).containsExactly("숙소에서 쉬는 편");
    }

    @Test
    void 총무_자리에는_방장만_앉힌다() throws Exception {
        // 1 총무·일정. 총무는 남의 이름으로 쓴 돈을 적고 지울 수 있다
        move(2, 1, null).andExpect(status().isForbidden());

        mvc.perform(patch("/api/trips/1/roles/assignments/2").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"roleId\": 1, \"version\": null }")).andExpect(status().isOk());
    }

    @Test
    void 보드는_같이_쓰니_남의_카드도_옮긴다() throws Exception {
        move(3, 4, null).andExpect(status().isOk());
    }

    @Test
    void 그사이_누가_옮겼으면_409() throws Exception {
        move(2, 4, null).andExpect(status().isOk());
        move(2, 5, 0).andExpect(status().isOk());
        // 첫 화면의 version 0 을 그대로 들고 온 두 번째 사람
        move(2, 6, 0).andExpect(status().isConflict());
        // 미배정인 줄 알고 끌어온 사람
        move(2, 6, null).andExpect(status().isConflict());
    }

    @Test
    void 미배정으로_옮기면_배정이_사라진다() throws Exception {
        move(2, 4, null).andExpect(status().isOk());
        move(2, null, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)]", hasSize(0)));
    }

    @Test
    void 다른_방_역할이나_참여자면_404() throws Exception {
        move(2, 999, null).andExpect(status().isNotFound());
        move(999, 4, null).andExpect(status().isNotFound());
    }

    @Test
    void 없는_방이면_404() throws Exception {
        mvc.perform(get("/api/trips/999/roles").session(minji)).andExpect(status().isNotFound());
        recommend(host).andExpect(status().isOk());
        mvc.perform(post("/api/trips/999/roles/recommend").session(host)).andExpect(status().isNotFound());
    }

    @Test
    void 총무는_방장이_아니면_넣지도_빼지도_못한다() throws Exception {
        move(host, 3, 1, versionOf(3)).andExpect(status().isOk());
        move(minji, 3, 4, versionOf(3)).andExpect(status().isForbidden());
        move(minji, 3, null, versionOf(3)).andExpect(status().isForbidden());
        move(host, 3, null, versionOf(3)).andExpect(status().isOk());
    }

    private ResultActions swap(MockHttpSession session, int myId, int otherId) throws Exception {
        var body = "{ \"myVersion\": " + versionOf(myId) + ", \"version\": " + versionOf(otherId) + " }";
        return mvc.perform(post("/api/trips/1/roles/assignments/" + otherId + "/swap").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 두_사람이_역할을_맞바꾼다() throws Exception {
        move(minji, 2, 5, null).andExpect(status().isOk());
        move(minji, 3, 4, null).andExpect(status().isOk());

        swap(minji, 2, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)].roleId").value(hasItem(4)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 3)].roleId").value(hasItem(5)));
    }

    @Test
    void 역할이_없는_친구에게는_넘겨준다() throws Exception {
        move(minji, 2, 5, null).andExpect(status().isOk());

        swap(minji, 2, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.memberId == 3)].roleId").value(hasItem(5)))
                .andExpect(jsonPath("$.assignments[?(@.memberId == 2)]", hasSize(0)));
    }

    @Test
    void 총무는_스스로_넘겨줄_수_있지만_남이_가져가지는_못한다() throws Exception {
        move(host, 2, 1, null).andExpect(status().isOk());

        swap(TestLogin.as(mvc, "도윤"), 3, 2).andExpect(status().isForbidden());
        swap(minji, 2, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments[?(@.roleId == 1)].memberId", contains(3)));
    }
}
