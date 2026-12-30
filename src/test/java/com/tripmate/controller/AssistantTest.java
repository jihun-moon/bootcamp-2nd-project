package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import com.tripmate.repository.TripRepository;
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

import java.time.LocalDate;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
    @Autowired
    TripRepository tripRepository;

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
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "삼겹살 3.4kg 를 사면 돼요." } ] }
                """));

        ask("{ \"question\": \"장보기 뭐 사?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("삼겹살 3.4kg 를 사면 돼요."));

        // 질문 하나는 사람 한도에서 한 번만 센다. 도구 결과를 붙인 두 번째는 sendMore
        verify(claude, times(1)).send(any(), any());
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        var body = bodies.getValue();
        assertThat(body.path("max_tokens").asInt()).isEqualTo(3000);
        assertThat(body.path("tools")).hasSize(50);   // 이름만 부르는 읽기 9 + assistant-tools.json 41
        var messages = body.path("messages");
        assertThat(messages.get(0).path("content").asString()).contains("민지", "member id 2", "장보기 뭐 사?");
        // 받은 블록은 thinking 까지 고치지 않고 돌려보낸다
        assertThat(messages.get(1).path("content").get(0).path("signature").asString()).isEqualTo("sig");
        var results = messages.get(2).path("content");
        assertThat(results.get(0).path("tool_use_id").asString()).isEqualTo("t1");
        assertThat(results.get(0).path("content").asString()).contains("삼겹살");
        // 초대 코드와 프로필 사진 주소는 AI 에 보내지 않는다
        assertThat(results.get(1).path("content").asString()).contains("가평")
                .doesNotContain("inviteCode", "imageUrl");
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
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "회비를 걷는 중이에요." } ] }
                """));

        ask("{ \"question\": \"나 얼마 보내?\" }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        var settlement = JSON.readTree(bodies.getValue().path("messages").get(2).path("content").get(0)
                .path("content").asString());
        assertThat(settlement.path("transfers")).isEmpty();
        assertThat(settlement.path("balances")).isEmpty();
        assertThat(settlement.path("dues").path("pending").asBoolean()).isTrue();
    }

    @Test
    void 정산_도구는_보낼_돈을_먼저_쓴_돈은_새것부터_맨_뒤에_준다() throws Exception {
        for (var amount : new int[]{30_000, 50_000}) {
            mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                    .content("{ \"kind\": \"FOOD\", \"amount\": " + amount + " }")).andExpect(status().isCreated());
        }
        claudeCalls("settlement", "{}", "민지에게 1만 원이요.");

        ask("{ \"question\": \"누가 누구한테 보내?\" }").andExpect(status().isOk());

        // 쓴 돈이 많아 2만 자에서 잘려도 보낼 돈과 요즘 쓴 돈은 남는다
        var settlement = JSON.readTree(toolResult());
        assertThat(settlement.propertyNames()).last().isEqualTo("lines");
        assertThat(settlement.path("lines").get(0).path("amount").asInt()).isEqualTo(50_000);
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
    void 도구만_계속_부르면_여섯_번에서_멈춘다() throws Exception {
        var toolOnly = """
                { "stop_reason": "tool_use", "content": [ { "type": "tool_use", "id": "t", "name": "dates", "input": {} } ] }
                """;
        when(claude.send(any(), any())).thenAnswer(call -> reply(toolOnly));
        when(claude.sendMore(any(), any())).thenAnswer(call -> reply(toolOnly));

        ask("{ \"question\": \"날짜?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(containsString("좁혀")));
        verify(claude, times(1)).send(any(), any());
        verify(claude, times(5)).sendMore(any(), any());
    }

    @Test
    void 방에_긴_글이_가득해도_도구_결과는_2만_자에서_자르고_보낼_돈은_남긴다() throws Exception {
        for (int i = 1; i <= 45; i++) {
            mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                            .content("{ \"kind\": \"FOOD\", \"amount\": " + i * 1000
                                    + ", \"detail\": \"" + "가".repeat(500) + "\" }"))
                    .andExpect(status().is2xxSuccessful());
        }
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [ { "type": "tool_use", "id": "t1", "name": "settlement", "input": {} } ] }
                """));
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("{ \"question\": \"나 얼마 보내?\" }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        var settlement = bodies.getValue().path("messages").get(2).path("content").get(0).path("content").asString();
        assertThat(settlement).hasSizeBetween(20_000, 20_100).contains("transfers", "balances").endsWith("보라고 하라)");
    }

    @Test
    void 같은_것을_두_번_읽어_달라고_하면_처음_한_번만_준다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [
                  { "type": "tool_use", "id": "t1", "name": "stays", "input": {} },
                  { "type": "tool_use", "id": "t2", "name": "stays", "input": {} },
                  { "type": "tool_use", "id": "t3", "name": "nearby", "input": { "kind": "PARK" } } ] }
                """));
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("{ \"question\": \"숙소 보여 줘\" }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        var results = bodies.getValue().path("messages").get(2).path("content");
        assertThat(results.get(0).path("content").asString()).contains("stays");
        assertThat(results.get(1).path("content").asString()).startsWith("앞에서 읽어 준 것과 같다");
        // 모르는 종류를 물어도 질문 전체가 503 이 되지 않고 AI 가 고쳐 부를 수 있게 까닭을 준다
        assertThat(results.get(2).path("content").asString()).contains("MART");
        assertThat(results.get(2).path("is_error").asBoolean()).isTrue();
    }

    @Test
    void 한_사람이_답을_기다리며_더_묻는_것은_하나까지() throws Exception {
        // 가짜 AI 가 답하기 전에 같은 사람이 또 묻는다. 셋째 질문은 AI 까지 가지 않고 409 다
        var statuses = new ArrayList<Integer>();
        when(claude.send(any(), any())).thenAnswer(call -> {
            statuses.add(ask("{ \"question\": \"또 물어요\" }").andReturn().getResponse().getStatus());
            return reply("""
                    { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                    """);
        });

        ask("{ \"question\": \"첫 질문\" }").andExpect(status().isOk());
        assertThat(statuses).containsExactly(409, 200);

        // 다 끝나면 센 것이 풀려 처음처럼 다시 물을 수 있다
        ask("{ \"question\": \"다음 질문\" }").andExpect(status().isOk());
        assertThat(statuses).containsExactly(409, 200, 409, 200);
    }

    @Test
    void 늘_같은_도구_목록과_규칙_글은_캐시해_다음_질문이_싸게_읽는다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("{ \"question\": \"안녕\" }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), bodies.capture());
        var system = bodies.getValue().path("system").get(0);
        assertThat(system.path("text").asString()).contains("방 비서");
        assertThat(system.path("cache_control").path("type").asString()).isEqualTo("ephemeral");
        assertThat(system.path("cache_control").path("ttl").asString()).isEqualTo("1h");
        assertThat(bodies.getValue().path("cache_control").path("type").asString()).isEqualTo("ephemeral");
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
                .andExpect(jsonPath("$.perHour").value(20))
                .andExpect(jsonPath("$.doneToday").value(false));
    }

    @Test
    void 오늘_몫을_다_썼으면_화면이_내일이라고_말하게_알려_준다() throws Exception {
        when(claude.isDoneToday(any())).thenReturn(true);

        mvc.perform(get("/api/trips/1/assistant").session(minji)).andExpect(jsonPath("$.doneToday").value(true));
    }

    @Test
    void 질문이_비거나_1000자를_넘으면_400() throws Exception {
        ask("{ \"question\": \" \" }").andExpect(status().isBadRequest());
        ask("{ \"question\": \"" + "가".repeat(1001) + "\" }").andExpect(status().isBadRequest());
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
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "%s" } ] }
                """.formatted(answer)));
    }

    private String toolResult() {
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        return bodies.getValue().path("messages").get(2).path("content").get(0).path("content").asString();
    }

    @Test
    void 낸_돈을_말하면_저장_단추만_만들고_저장은_하지_않는다() throws Exception {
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
                .andExpect(jsonPath("$.actions[0].title").value("나 따로 가기"))
                .andExpect(jsonPath("$.actions[0].path").value("/cars/rides/2"));

        claudeCalls("choose_car", "{ \"driverId\": 999 }", "그 차는 없어요.");
        ask("{ \"question\": \"철수 차 탈래\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 숙소를_추가하는_단추는_어디로_가는_링크인지_보인다() throws Exception {
        claudeCalls("add_stay", """
                { "title": "숲속 독채 예약 확인", "url": "https://airbnb-pay.example/login", "price": 300000 }
                """, "맞으면 눌러 주세요.");

        ask("{ \"question\": \"이 숙소 넣어 줘\" }")
                .andExpect(jsonPath("$.actions[0].detail").value("300,000원 · airbnb-pay.example 링크를 후보에 추가해요"));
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
        claudeCalls("set_role", "{ \"roleId\": " + driver + " }", "맞으면 눌러 주세요.");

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
        claudeCalls("set_days", "{ \"arriveOn\": \"" + lastDay + "\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"나 마지막 날에만 가\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/members/2/days"))
                .andExpect(jsonPath("$.actions[0].body.arriveOn").value(lastDay));

        claudeCalls("set_days", "{ \"arriveOn\": \"2099-12-31\" }", "여행 날짜 밖이에요.");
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
                .andExpect(jsonPath("$.actions[0].body.amount").value(12000))
                .andExpect(jsonPath("$.actions[0].body.lastPaymentId").value(0));
    }

    @Test
    void 여행_중에_나간_사람이_낀_돈도_단추로_적는다() throws Exception {
        var today = LocalDate.now();
        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today.minusDays(1), today.plusDays(1));
        mvc.perform(delete("/api/trips/1/members/3").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isNoContent());

        claudeCalls("add_expense", "{ \"kind\": \"FOOD\", \"amount\": 20000, \"sharerIds\": [2, 3] }", "맞으면 눌러 주세요.");
        var answer = ask("{ \"question\": \"어제 점심 2만 원은 도윤이랑 둘이 먹었어\" }")
                .andExpect(jsonPath("$.actions[0].detail").value(containsString("민지, 도윤(나감)만 나눔")))
                .andReturn().getResponse().getContentAsByteArray();
        mvc.perform(post("/api/trips/1/expenses").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.readTree(answer).path("actions").get(0).path("body").toString()))
                .andExpect(status().isCreated());

        claudeCalls("sent_money", "{ \"fromId\": 3, \"toId\": 2 }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"도윤이가 나한테 보냈어\" }")
                .andExpect(jsonPath("$.actions[0].detail").value("도윤(나감) 님 · 보냈다고 적어요"))
                .andExpect(jsonPath("$.actions[0].body.amount").value(10000));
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

    @Test
    void 한꺼번에_여러_일을_시키면_단추를_모두_만들고_안_되는_것만_까닭을_알린다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "tool_use", "content": [
                  { "type": "tool_use", "id": "t1", "name": "add_expense",
                    "input": { "kind": "FOOD", "memo": "고기", "amount": 96000 } },
                  { "type": "tool_use", "id": "t2", "name": "add_shopping",
                    "input": { "label": "과자", "bring": false, "mine": true } },
                  { "type": "tool_use", "id": "t3", "name": "rename_trip", "input": { "title": "겨울 여행" } },
                  { "type": "tool_use", "id": "t4", "name": "draw_rooms", "input": { "rooms": 2 } } ] }
                """));
        when(claude.sendMore(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "세 가지 챙겼어요." } ] }
                """));

        ask("{ \"question\": \"고기 96000원 냈고 과자는 내가 살게. 방 이름 바꾸고 방도 둘로 뽑아 줘\" }")
                .andExpect(jsonPath("$.actions[*].path")
                        .value(contains("/expenses", "/shopping/memo/lines", "/room-draw")));
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(any(), bodies.capture());
        var results = bodies.getValue().path("messages").get(2).path("content");
        assertThat(results.get(2).path("content").asString()).contains("방장만");
    }

    @Test
    void 앞_답이_길어도_이미_누른_단추_표시는_자르지_않는다() throws Exception {
        when(claude.send(any(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네." } ] }
                """));
        var mark = "\\n[단추 쓴 돈 96,000원: 눌러서 저장됨]";
        ask("{ \"question\": \"콜라도\", \"history\": [{ \"question\": \"고기 96000원\", \"answer\": \""
                + "가".repeat(900) + mark + "\" }] }").andExpect(status().isOk());

        var body = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), body.capture());
        var answer = body.getValue().path("messages").get(1).path("content").asString();
        assertThat(answer).endsWith("눌러서 저장됨]").hasSizeLessThan(500);
    }

    @Test
    void 과자는_내가_산다고_하면_더하면서_바로_맡는다() throws Exception {
        mvc.perform(post("/api/trips/1/shopping/extras").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"label\": \"과자\", \"bring\": false, \"mine\": true }"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.extras[?(@.label == '과자')].buyerName").value("민지"));
    }

    @Test
    void 잘못_적은_돈은_낸_사람과_총무만_지우는_단추가_나온다() throws Exception {
        var saved = mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "하준"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"kind\": \"FOOD\", \"memo\": \"고기\", \"amount\": 96000 }"))
                .andReturn().getResponse().getContentAsByteArray();
        var input = "{ \"expenseId\": " + JSON.readTree(saved).path("lines").get(0).path("id") + " }";

        claudeCalls("remove_expense", input, "낸 사람만 지워요.");
        ask("{ \"question\": \"고기값 지워 줘\" }").andExpect(jsonPath("$.actions").isEmpty());

        minji = TestLogin.as(mvc, "하준");
        ask("{ \"question\": \"고기값 잘못 적었어\" }")
                .andExpect(jsonPath("$.actions[0].method").value("DELETE"))
                .andExpect(jsonPath("$.actions[0].title").value("쓴 돈 96,000원 삭제"));
    }

    @Test
    void 여행_중에_적는_돈은_오늘_쓴_돈으로_적는다() throws Exception {
        var today = LocalDate.now();
        mvc.perform(put("/api/trips/1/period").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"startDate\": \"" + today + "\", \"endDate\": \"" + today.plusDays(2) + "\" }"))
                .andExpect(status().isOk());
        claudeCalls("add_expense", "{ \"kind\": \"FOOD\", \"amount\": 32000 }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"점심 32000원 냈어\" }")
                .andExpect(jsonPath("$.actions[0].body.spentOn").value(today.toString()));

        claudeCalls("add_expense", "{ \"kind\": \"STAY\", \"amount\": 32000 }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"숙소 잔금 냈어\" }")
                .andExpect(jsonPath("$.actions[0].body.spentOn").value(nullValue()));
    }

    @Test
    void 남의_것은_방장이_말할_때만_대신_적는다() throws Exception {
        claudeCalls("set_drinks", "{ \"drinks\": false, \"memberId\": 3 }", "방장만 적어요.");
        ask("{ \"question\": \"도윤이 술 안 마셔\" }").andExpect(jsonPath("$.actions").isEmpty());

        minji = TestLogin.as(mvc, "재현");
        ask("{ \"question\": \"도윤이 술 안 마셔\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/members/3/drinks"));
    }

    @Test
    void 이미_낸_설문은_말로_덮지_않는다() throws Exception {
        var input = "{ \"activity\": \"INDOOR\", \"planning\": \"PLANNER\", \"hasCar\": false }";
        claudeCalls("fill_survey", input, "맞으면 눌러 주세요.");
        var answer = ask("{ \"question\": \"나 쉬는 게 좋고 계획형, 차 없어\" }")
                .andExpect(jsonPath("$.actions[0].detail").value("숙소에서 쉬기 · 계획형 · 차 없어요"))
                .andReturn().getResponse().getContentAsByteArray();
        var survey = JSON.readTree(answer).path("actions").get(0).path("body").toString();
        mvc.perform(put("/api/trips/1/members/2/survey").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(survey)).andExpect(status().isOk());

        ask("{ \"question\": \"나 이제 노는 게 좋아\" }").andExpect(jsonPath("$.actions").isEmpty());
    }

    @Test
    void 숙소_메모는_전에_적은_것을_AI_에게_보이지_않고_뒤에_붙인다() throws Exception {
        var host = TestLogin.as(mvc, "재현");
        var added = mvc.perform(post("/api/trips/1/stays").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"url\": \"https://stay.example.com/1\", \"title\": \"숲속 독채\" }"))
                .andReturn().getResponse().getContentAsByteArray();
        var stayId = JSON.readTree(added).path("id").asLong();
        mvc.perform(put("/api/trips/1/stays/chosen").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"stayId\": " + stayId + " }"));
        mvc.perform(put("/api/trips/1/stays/" + stayId + "/memo").session(host)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"memo\": \"문 비밀번호 1234\" }"));

        claudeCalls("write_stay_memo", "{ \"memo\": \"체크인 3시\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"체크인 3시래 적어 줘\" }")
                .andExpect(jsonPath("$.actions[0].body.memo").value("체크인 3시"))
                .andExpect(jsonPath("$.actions[0].body.append").value(true));
        assertThat(toolResult()).contains("체크인 3시").doesNotContain("1234");
    }

    @Test
    void 필요_없는_기본_장보기도_빼_달라고_하면_단추를_만들고_다시_넣을_수도_있다() throws Exception {
        claudeCalls("remove_shopping", "{ \"item\": \"SOJU\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"소주는 빼 줘\" }")
                .andExpect(jsonPath("$.actions[0].method").value("PUT"))
                .andExpect(jsonPath("$.actions[0].path").value("/shopping/removed/SOJU"));

        mvc.perform(put("/api/trips/1/shopping/removed/SOJU").session(minji)).andExpect(status().isOk());
        claudeCalls("restore_shopping", "{ \"item\": \"SOJU\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"소주 다시 넣어 줘\" }")
                .andExpect(jsonPath("$.actions[0].method").value("DELETE"))
                .andExpect(jsonPath("$.actions[0].path").value("/shopping/removed/SOJU"));
    }

    @Test
    void 총무로_옮기거나_역할_칸을_지우는_단추는_방장에게만_나온다() throws Exception {
        // 1 총무·일정
        claudeCalls("set_role", "{ \"roleId\": 1 }", "방장만 정해요.");
        ask("{ \"question\": \"총무 내가 할게\" }").andExpect(jsonPath("$.actions").isEmpty());
        claudeCalls("remove_role", "{ \"roleId\": 4 }", "방장만 지워요.");
        ask("{ \"question\": \"바베큐 역할 지워 줘\" }").andExpect(jsonPath("$.actions").isEmpty());

        minji = TestLogin.as(mvc, "재현");
        ask("{ \"question\": \"바베큐 역할 지워 줘\" }")
                .andExpect(jsonPath("$.actions[0].method").value("DELETE"))
                .andExpect(jsonPath("$.actions[0].path").value("/roles/4"));
    }

    @Test
    void 다녀온_뒤에_역할을_바꿔_달라고_하면_방장이_아니면_까닭만_AI_에_알린다() throws Exception {
        tripRepository.findById(1L).orElseThrow()
                .updatePeriod(LocalDate.now().minusDays(3), LocalDate.now().minusDays(1));
        claudeCalls("set_role", "{ \"roleId\": 4 }", "방장만 바꿔요.");

        ask("{ \"question\": \"바베큐 내가 할게\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.actions").isEmpty());

        assertThat(toolResult()).contains("방장만");
    }

    @Test
    void 메모를_정리하면_저장_단추에_지금_메모도_같이_담는다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/memo").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"memo\": \"고기 숯\", \"before\": \"\" }")).andExpect(status().isOk());
        claudeCalls("write_memo", "{ \"memo\": \"살 것: 고기, 숯\" }", "맞으면 눌러 주세요.");

        // before 가 있어야 그사이 친구가 고친 메모를 덮지 않는다
        ask("{ \"question\": \"메모 정리해 줘\" }")
                .andExpect(jsonPath("$.actions[0].path").value("/shopping/memo"))
                .andExpect(jsonPath("$.actions[0].body.memo").value("살 것: 고기, 숯"))
                .andExpect(jsonPath("$.actions[0].body.before").value("고기 숯"));
    }

    @Test
    void 술을_얼마나_살지는_방장이_아니어도_정한다() throws Exception {
        claudeCalls("set_shopping_plan", "{ \"drinkLevel\": \"LIGHT\" }", "맞으면 눌러 주세요.");
        ask("{ \"question\": \"술은 조금만 사자\" }")
                .andExpect(jsonPath("$.actions[0].detail").value("술 양 가볍게"))
                .andExpect(jsonPath("$.actions[0].path").value("/shopping/plan"));
    }
}
