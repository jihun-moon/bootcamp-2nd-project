package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 방 비서. Claude 는 가짜로 바꾸고, 도구를 부르면 서버가 이 방 정보를 붙여 다시 보내는지 본다. 예시 방(id 1), 2 민지
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AssistantTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ClaudeClient claude;

    MockHttpSession minji;

    @BeforeEach
    void setUp() throws Exception {
        when(claude.enabled()).thenReturn(true);
        // 진짜 newRequest 처럼 답 길이 상한과 시스템 글을 넣은 요청을 돌려준다
        when(claude.newRequest(anyInt(), anyString())).thenAnswer(call -> JSON.createObjectNode()
                .put("max_tokens", call.<Integer>getArgument(0)).put("system", call.<String>getArgument(1)));
        minji = TestLogin.as(mvc, "민지");
    }

    private ResultActions ask(String body) throws Exception {
        return mvc.perform(post("/api/trips/1/assistant").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static JsonNode reply(String json) {
        return JSON.readTree(json);
    }

    @Test
    void 키가_없으면_부르지_않고_안내만() throws Exception {
        when(claude.enabled()).thenReturn(false);

        mvc.perform(get("/api/trips/1/assistant").session(minji)).andExpect(jsonPath("$.enabled").value(false));
        ask("{ \"question\": \"나 뭐 해?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").doesNotExist())
                .andExpect(jsonPath("$.message").isNotEmpty());
        verify(claude, never()).send(any(), any());
    }

    @Test
    void 도구를_부르면_이_방_정보를_붙여_다시_묻고_글로_답한다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [
                  { "type": "thinking", "thinking": "", "signature": "sig" },
                  { "type": "tool_use", "id": "t1", "name": "shopping", "input": {} },
                  { "type": "tool_use", "id": "t2", "name": "trip_overview", "input": {} } ] }
                """));
        when(claude.sendMore(any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "삼겹살 3.4kg 를 사면 돼요." } ] }
                """));

        ask("{ \"question\": \"장보기 뭐 사?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("삼겹살 3.4kg 를 사면 돼요."));

        // 질문 하나는 사람 한도에서 한 번만 센다. 도구 결과를 붙인 두 번째는 sendMore
        verify(claude, times(1)).send(any(), any());
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(bodies.capture());
        var body = bodies.getValue();
        assertThat(body.path("max_tokens").asInt()).isEqualTo(1200);
        assertThat(body.path("tools")).hasSize(29);   // 읽기 8 + 대신 채우는 단추 19 + 화면 열기 1 + 메뉴 누르기 1
        var messages = body.path("messages");
        assertThat(messages.get(0).path("content").asString()).contains("민지", "member id 2", "장보기 뭐 사?");
        // 받은 블록은 thinking 까지 고치지 않고 돌려보낸다
        assertThat(messages.get(1).path("content").get(0).path("signature").asString()).isEqualTo("sig");
        var results = messages.get(2).path("content");
        assertThat(results.get(0).path("tool_use_id").asString()).isEqualTo("t1");
        assertThat(results.get(0).path("content").asString()).contains("삼겹살");
        // 초대 코드는 AI 에 보내지 않는다
        assertThat(results.get(1).path("content").asString()).contains("가평").doesNotContain("inviteCode");
    }

    @Test
    void 회비를_걷는_중이면_정산_도구에_돌려줄_줄을_보내지_않는다() throws Exception {
        mvc.perform(put("/api/trips/1/dues").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": 100000, \"collectorId\": 3 }"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/dues/paid/2").session(minji)).andExpect(status().isOk());
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [ { "type": "tool_use", "id": "t1", "name": "settlement", "input": {} } ] }
                """));
        when(claude.sendMore(any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "회비를 걷는 중이에요." } ] }
                """));

        ask("{ \"question\": \"나 얼마 보내?\" }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(bodies.capture());
        var settlement = JSON.readTree(bodies.getValue().path("messages").get(2).path("content").get(0)
                .path("content").asString());
        assertThat(settlement.path("transfers")).isEmpty();
        assertThat(settlement.path("balances")).isEmpty();
        assertThat(settlement.path("dues").path("pending").asBoolean()).isTrue();
    }

    @Test
    void 앞의_문답을_같이_보내_이어_묻는다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("""
                { "question": "그럼 거긴 얼마야?",
                  "history": [ { "question": "숙소 어디가 좋아?", "answer": "숲속 독채가 맞아요" } ] }
                """).andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), bodies.capture());
        var messages = bodies.getValue().path("messages");
        assertThat(messages).hasSize(3);
        assertThat(messages.get(1).path("role").asString()).isEqualTo("assistant");
        assertThat(messages.get(1).path("content").asString()).isEqualTo("숲속 독채가 맞아요");
    }

    @Test
    void 거절하면_정해진_말로_답한다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "refusal", "content": [] }
                """));

        ask("{ \"question\": \"아무거나\" }")
                .andExpect(jsonPath("$.answer").value(containsString("여행 준비")));
    }

    @Test
    void 도구만_계속_부르면_네_번에서_멈춘다() throws Exception {
        var toolOnly = """
                { "stop_reason": "tool_use", "content": [ { "type": "tool_use", "id": "t", "name": "dates", "input": {} } ] }
                """;
        when(claude.send(any(), any())).thenAnswer(call -> reply(toolOnly));
        when(claude.sendMore(any())).thenAnswer(call -> reply(toolOnly));

        ask("{ \"question\": \"날짜?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(containsString("좁혀")));
        verify(claude, times(1)).send(any(), any());
        verify(claude, times(3)).sendMore(any());
    }

    @Test
    void 앞의_긴_답은_줄여서_보낸다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("{ \"question\": \"그럼?\", \"history\": [ { \"question\": \"숙소?\", \"answer\": \""
                + "가".repeat(1000) + "\" } ] }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), bodies.capture());
        assertThat(bodies.getValue().path("messages").get(1).path("content").asString()).hasSize(401);
    }

    @Test
    void 남은_질문_수를_알려_준다() throws Exception {
        when(claude.left(any())).thenReturn(7);
        when(claude.perHour()).thenReturn(ClaudeClient.PER_HOUR);

        mvc.perform(get("/api/trips/1/assistant").session(minji))
                .andExpect(jsonPath("$.left").value(7))
                .andExpect(jsonPath("$.perHour").value(20));
    }

    @Test
    void 질문이_비거나_300자를_넘으면_400() throws Exception {
        ask("{ \"question\": \" \" }").andExpect(status().isBadRequest());
        ask("{ \"question\": \"" + "가".repeat(301) + "\" }").andExpect(status().isBadRequest());
    }

    @Test
    void 방_사람이_아니면_못_묻는다() throws Exception {
        mvc.perform(post("/api/trips/1/assistant").contentType(MediaType.APPLICATION_JSON)
                .content("{ \"question\": \"나 뭐 해?\" }")).andExpect(status().isUnauthorized());
    }

    // Claude 가 도구 하나를 부르고, 결과를 받은 뒤 answer 로 답하게 한다
    private void claudeCalls(String tool, String input, String answer) {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [
                  { "type": "tool_use", "id": "t1", "name": "%s", "input": %s } ] }
                """.formatted(tool, input)));
        when(claude.sendMore(any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "%s" } ] }
                """.formatted(answer)));
    }

    private String toolResult() {
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(bodies.capture());
        return bodies.getValue().path("messages").get(2).path("content").get(0).path("content").asString();
    }

    @Test
    void 낸_돈을_말하면_적기_단추만_만들고_저장은_하지_않는다() throws Exception {
        claudeCalls("add_expense", "{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }", "맞으면 눌러 주세요.");

        ask("{ \"question\": \"고기 9만 6천원 내가 냈어\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.actions.length()").value(1))
                .andExpect(jsonPath("$.actions[0].title").value("쓴 돈 96,000원"))
                .andExpect(jsonPath("$.actions[0].detail").value(containsString("민지 님이 냄")))
                .andExpect(jsonPath("$.actions[0].method").value("POST"))
                .andExpect(jsonPath("$.actions[0].path").value("/expenses"))
                .andExpect(jsonPath("$.actions[0].body.amount").value(96000));

        mvc.perform(get("/api/trips/1/settlement").session(minji)).andExpect(jsonPath("$.lines.length()").value(0));
    }

    @Test
    void 단추에_담긴_값을_저장_API_에_보내면_그대로_적힌다() throws Exception {
        claudeCalls("add_expense", "{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }", "맞으면 눌러 주세요.");
        var answer = ask("{ \"question\": \"고기 9만 6천원 내가 냈어\" }").andReturn().getResponse().getContentAsByteArray();
        var body = JSON.readTree(answer).path("actions").get(0).path("body").toString();

        mvc.perform(post("/api/trips/1/expenses").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    @Test
    void 방장이_아니면_모이는_곳_단추를_만들지_않고_까닭을_AI_에_알린다() throws Exception {
        claudeCalls("set_meet", "{ \"time\": \"09:00\", \"place\": \"합정역\" }", "모이는 곳은 방장만 정해요.");

        ask("{ \"question\": \"9시 합정역에서 모이자\" }").andExpect(jsonPath("$.actions").isEmpty());
        assertThat(toolResult()).contains("방장만");
    }

    @Test
    void 차를_묻으면_누가_어느_차인지_읽고_탈_차를_고르는_단추를_만든다() throws Exception {
        claudeCalls("cars", "{}", "아직 차가 없어요.");
        ask("{ \"question\": \"나 어느 차 타?\" }").andExpect(status().isOk());
        assertThat(toolResult()).contains("separateIds");

        claudeCalls("choose_car", "{}", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"나는 기차 타고 따로 갈게\" }")
                .andExpect(jsonPath("$.actions[0].title").value("따로 가요"))
                .andExpect(jsonPath("$.actions[0].path").value("/cars/rides/2"));

        claudeCalls("choose_car", "{ \"driverId\": 999 }", "그 차는 없어요.");
        ask("{ \"question\": \"철수 차 탈래\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 이_방에_없는_사람이나_범위를_넘는_금액은_단추가_안_된다() throws Exception {
        claudeCalls("nudge", "{ \"memberIds\": [999], \"kind\": \"SURVEY\" }", "누구인지 모르겠어요.");
        ask("{ \"question\": \"철수 콕 찔러 줘\" }").andExpect(jsonPath("$.actions").isEmpty());

        claudeCalls("add_expense", "{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": -5 }", "금액을 다시 알려 주세요.");
        ask("{ \"question\": \"고기 -5원\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 채팅에서_끝낼_수_없는_일은_그_화면을_여는_단추를_만든다() throws Exception {
        claudeCalls("open_screen", "{ \"screen\": \"SURVEY\", \"todo\": \"설문 1분 답하기\" }", "설문만 하면 돼요.");
        ask("{ \"question\": \"나 지금 뭐 하면 돼?\" }").andExpect(jsonPath("$.actions[0].method").value("GET"))
                .andExpect(jsonPath("$.actions[0].path").value("/survey"))
                .andExpect(jsonPath("$.actions[0].detail").value("설문 화면에서 해요"));
    }

    @Test
    void 글씨를_키우거나_친구를_부르는_법을_물으면_그_메뉴를_누르는_단추를_만든다() throws Exception {
        claudeCalls("press_menu", "{ \"menu\": \"BIG_TEXT\" }", "눌러서 키워 보세요.");
        ask("{ \"question\": \"글씨가 작아서 안 보여\" }").andExpect(jsonPath("$.actions[0].method").value("CLICK"))
                .andExpect(jsonPath("$.actions[0].path").value("#btn-big-text"));
    }

    @Test
    void 돈_규칙은_방장만_단추가_나오고_말하지_않은_칸은_그대로_둔다() throws Exception {
        var input = "{ \"driverPaysFuel\": false }";
        claudeCalls("set_rules", input, "맞으면 눌러 주세요.");
        ask("{ \"question\": \"운전자는 기름값 빼 주자\" }").andExpect(jsonPath("$.actions").isEmpty());
        assertThat(toolResult()).contains("방장만");

        minji = TestLogin.as(mvc, "재현");
        ask("{ \"question\": \"운전자는 기름값 빼 주자\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/rules"))
                .andExpect(jsonPath("$.actions[0].body.driverPaysFuel").value(false));
    }

    @Test
    void 당번을_뽑아_달라고_하면_뽑는_단추를_만든다() throws Exception {
        claudeCalls("draw_duty", "{ \"duty\": \"설거지\" }", "눌러서 뽑아 주세요.");
        ask("{ \"question\": \"설거지 누가 할지 뽑아 줘\" }")
                .andExpect(jsonPath("$.actions[0].title").value("설거지 당번"))
                .andExpect(jsonPath("$.actions[0].path").value("/duty-draw"));
    }

    @Test
    void 역할을_맡겠다고_하면_내_카드를_옮기는_단추를_만든다() throws Exception {
        var roles = mvc.perform(get("/api/trips/1/roles").session(minji))
                .andReturn().getResponse().getContentAsByteArray();
        var driver = JSON.readTree(roles).path("roles").valueStream()
                .filter(role -> role.path("title").asString().equals("운전"))
                .findFirst().orElseThrow().path("id").asLong();
        claudeCalls("claim_role", "{ \"roleId\": " + driver + " }", "맞으면 눌러 주세요.");

        ask("{ \"question\": \"운전은 내가 할게\" }")
                .andExpect(jsonPath("$.actions[0].title").value("운전"))
                .andExpect(jsonPath("$.actions[0].path").value("/roles/assignments/2"))
                .andExpect(jsonPath("$.actions[0].body.roleId").value(driver));
    }

    @Test
    void 방장이_아니면_역할을_한꺼번에_나누거나_날짜를_정하는_단추를_만들지_않는다() throws Exception {
        claudeCalls("recommend_roles", "{}", "방장만 할 수 있어요.");
        ask("{ \"question\": \"역할 나눠 줘\" }").andExpect(jsonPath("$.actions").isEmpty());

        claudeCalls("set_period", "{ \"startDate\": \"2099-01-15\", \"endDate\": \"2099-01-17\" }", "방장만 정해요.");
        ask("{ \"question\": \"1월 15일부터 17일로 하자\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 늦게_온다고_하면_여행_날짜_안에서만_단추를_만든다() throws Exception {
        var trip = mvc.perform(get("/api/trips/1").session(minji)).andReturn().getResponse().getContentAsByteArray();
        var lastDay = JSON.readTree(trip).path("endDate").asString();
        claudeCalls("set_my_days", "{ \"arriveOn\": \"" + lastDay + "\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"나 마지막 날에만 가\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/members/2/days"))
                .andExpect(jsonPath("$.actions[0].body.arriveOn").value(lastDay));

        claudeCalls("set_my_days", "{ \"arriveOn\": \"2099-12-31\" }", "여행 날짜 밖이에요.");
        ask("{ \"question\": \"12월 31일에 가\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 돈을_보냈다고_하면_금액은_정산_표에서_가져온다() throws Exception {
        claudeCalls("sent_money", "{ \"toId\": 1 }", "보낼 돈이 없어요.");
        ask("{ \"question\": \"재현이한테 보냈어\" }").andExpect(jsonPath("$.actions").isEmpty());

        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }"))
                .andExpect(status().isCreated());
        claudeCalls("sent_money", "{ \"toId\": 1, \"amount\": 5 }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"재현이한테 보냈어\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/payments"))
                .andExpect(jsonPath("$.actions[0].body.amount").value(12000));
    }

    @Test
    void 회비를_걷지_않으면_냈다는_단추가_없고_술은_내_것만_적는다() throws Exception {
        claudeCalls("paid_dues", "{}", "걷는 회비가 없어요.");
        ask("{ \"question\": \"회비 냈어\" }").andExpect(jsonPath("$.actions").isEmpty());

        claudeCalls("set_drinks", "{ \"drinks\": false }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"나 술 안 마셔\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/members/2/drinks"))
                .andExpect(jsonPath("$.actions[0].body.drinks").value(false));
    }
}
