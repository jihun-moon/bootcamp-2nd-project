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
import static org.mockito.ArgumentMatchers.anyLong;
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
        verify(claude, never()).send(anyLong(), any());
    }

    @Test
    void 도구를_부르면_이_방_정보를_붙여_다시_묻고_글로_답한다() throws Exception {
        when(claude.send(anyLong(), any())).thenReturn(reply("""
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
        verify(claude, times(1)).send(anyLong(), any());
        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).sendMore(bodies.capture());
        var body = bodies.getValue();
        assertThat(body.path("max_tokens").asInt()).isEqualTo(1200);
        assertThat(body.path("tools")).hasSize(7);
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
        when(claude.send(anyLong(), any())).thenReturn(reply("""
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
        when(claude.send(anyLong(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("""
                { "question": "그럼 거긴 얼마야?",
                  "history": [ { "question": "숙소 어디가 좋아?", "answer": "숲속 독채가 맞아요" } ] }
                """).andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(anyLong(), bodies.capture());
        var messages = bodies.getValue().path("messages");
        assertThat(messages).hasSize(3);
        assertThat(messages.get(1).path("role").asString()).isEqualTo("assistant");
        assertThat(messages.get(1).path("content").asString()).isEqualTo("숲속 독채가 맞아요");
    }

    @Test
    void 거절하면_정해진_말로_답한다() throws Exception {
        when(claude.send(anyLong(), any())).thenReturn(reply("""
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
        when(claude.send(anyLong(), any())).thenAnswer(call -> reply(toolOnly));
        when(claude.sendMore(any())).thenAnswer(call -> reply(toolOnly));

        ask("{ \"question\": \"날짜?\" }").andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(containsString("좁혀")));
        verify(claude, times(1)).send(anyLong(), any());
        verify(claude, times(3)).sendMore(any());
    }

    @Test
    void 앞의_긴_답은_줄여서_보낸다() throws Exception {
        when(claude.send(anyLong(), any())).thenReturn(reply("""
                { "stop_reason": "end_turn", "content": [ { "type": "text", "text": "네" } ] }
                """));

        ask("{ \"question\": \"그럼?\", \"history\": [ { \"question\": \"숙소?\", \"answer\": \""
                + "가".repeat(1000) + "\" } ] }").andExpect(status().isOk());

        var bodies = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(anyLong(), bodies.capture());
        assertThat(bodies.getValue().path("messages").get(1).path("content").asString()).hasSize(401);
    }

    @Test
    void 남은_질문_수를_알려_준다() throws Exception {
        when(claude.left(2L)).thenReturn(7);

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
}
