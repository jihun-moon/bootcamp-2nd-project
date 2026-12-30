package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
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

// 설문 끝 "나의 여행 유형". AI 가 없으면 설문 규칙 9가지, 있으면 AI 가 지은 이름. 예시 방(id 1), 2 민지, 3 도윤
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SurveyTypeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BODY = """
            { "activity": "OUTDOOR", "planning": "SPONTANEOUS", "hasCar": true, "separateDeparture": false, "departure": "서울 마포구",
              "mobilityLimited": true, "avoid": ["MONEY"], "preferences": { "PRIVATE_BBQ": 5 },
              "wish": "  새벽에 별 보기  " }
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ClaudeClient claude;

    MockHttpSession minji;

    @BeforeEach
    void setUp() throws Exception {
        // 진짜 newRequest 처럼 답 길이 상한과 시스템 글을 넣은 요청을 돌려준다
        when(claude.newRequest(anyInt(), anyString())).thenAnswer(call -> JSON.createObjectNode()
                .put("max_tokens", call.<Integer>getArgument(0)).put("system", call.<String>getArgument(1)));
        minji = TestLogin.as(mvc, "민지");
        mvc.perform(put("/api/trips/1/members/2/survey").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
    }

    private ResultActions type(MockHttpSession session, int memberId) throws Exception {
        return mvc.perform(post("/api/trips/1/members/" + memberId + "/survey/type").session(session));
    }

    @Test
    void 하고_싶은_것은_앞뒤_빈칸을_떼고_남는다() throws Exception {
        mvc.perform(get("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "도윤")))
                .andExpect(jsonPath("$.wish").value("새벽에 별 보기"));
    }

    @Test
    void AI_가_없으면_설문_규칙으로_정한_유형() throws Exception {
        when(claude.enabled()).thenReturn(false);

        type(minji, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("즉흥 모험가"))
                .andExpect(jsonPath("$.ai").value(false));
        verify(claude, never()).send(any(), any());
    }

    @Test
    void AI_가_지은_이름은_카드에_맞게_자르고_이동_제약과_출발_동네는_보내지_않는다() throws Exception {
        when(claude.enabled()).thenReturn(true);
        when(claude.send(any(), any())).thenReturn(JSON.readTree("""
                { "stop_reason": "end_turn", "content": [ { "type": "text",
                  "text": "{\\"name\\": \\"별 보는 새벽 산책러 겸 바베큐 장인\\", \\"line\\": \\"밤하늘을 좋아해요\\", \\"tags\\": [\\"별\\", \\"새벽\\", \\"바베큐\\", \\"넷째\\"]}" } ] }
                """));

        type(minji, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("별 보는 새벽 산책러 겸 ".substring(0, 14)))
                .andExpect(jsonPath("$.tags.length()").value(3))
                .andExpect(jsonPath("$.ai").value(true));

        var body = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), body.capture());
        var facts = body.getValue().path("messages").get(0).path("content").asString();
        assertThat(facts).contains("즉흥 모험가", "새벽에 별 보기", "개별 바베큐 5점", "돈 관리");
        assertThat(facts).doesNotContain("마포", "이동");
        assertThat(body.getValue().path("output_config").path("format").path("type").asString())
                .isEqualTo("json_schema");
    }

    // AI 가 name 이라는 이름을 지어 오는 답
    private void aiNames(String name) throws Exception {
        when(claude.enabled()).thenReturn(true);
        when(claude.send(any(), any())).thenReturn(JSON.readTree("""
                { "stop_reason": "end_turn", "content": [ { "type": "text",
                  "text": "{\\"name\\": \\"%s\\", \\"line\\": \\"밤하늘을 좋아해요\\", \\"tags\\": [\\"별\\"]}" } ] }
                """.formatted(name)));
    }

    @Test
    void 한_번_지은_유형은_저장해_두고_다시_열어도_AI_를_부르지_않는다() throws Exception {
        aiNames("새벽 산책러");
        type(minji, 2).andExpect(jsonPath("$.name").value("새벽 산책러"));
        aiNames("다른 이름");

        type(minji, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("새벽 산책러"))
                .andExpect(jsonPath("$.tags[0]").value("별"))
                .andExpect(jsonPath("$.ai").value(true));
        verify(claude, times(1)).send(any(), any());
    }

    @Test
    void 다시_짓기를_누르거나_설문을_다시_하면_새로_짓는다() throws Exception {
        aiNames("새벽 산책러");
        type(minji, 2);
        aiNames("다른 이름");
        mvc.perform(post("/api/trips/1/members/2/survey/type?again=true").session(minji))
                .andExpect(jsonPath("$.name").value("다른 이름"));
        type(minji, 2).andExpect(jsonPath("$.name").value("다른 이름"));

        aiNames("설문 다시 한 이름");
        mvc.perform(put("/api/trips/1/members/2/survey").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
        type(minji, 2).andExpect(jsonPath("$.name").value("설문 다시 한 이름"));
    }

    @Test
    void AI_가_실패해도_기본_유형으로_답한다() throws Exception {
        when(claude.enabled()).thenReturn(true);
        when(claude.send(any(), any())).thenThrow(new ResourceAccessException("timeout"));

        type(minji, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("즉흥 모험가"))
                .andExpect(jsonPath("$.ai").value(false));
    }

    @Test
    void 다시_짓다가_한도에_걸리면_전에_지은_이름이_남는다() throws Exception {
        aiNames("새벽 산책러");
        type(minji, 2);
        when(claude.send(any(), any())).thenThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS));

        mvc.perform(post("/api/trips/1/members/2/survey/type?again=true").session(minji))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("새벽 산책러"));
    }

    @Test
    void 남의_유형은_못_짓는다() throws Exception {
        type(TestLogin.as(mvc, "도윤"), 2).andExpect(status().isForbidden());
    }

    @Test
    void 설문_전이면_404() throws Exception {
        type(TestLogin.as(mvc, "도윤"), 3).andExpect(status().isNotFound());
    }
}
