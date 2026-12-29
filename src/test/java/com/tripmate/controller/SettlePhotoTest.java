package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import com.tripmate.entity.ExpenseKind;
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
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Base64;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasLength;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 영수증 사진 읽기. Claude 는 가짜로 바꾸고, 읽은 값을 거르는지와 정산에 바로 적지 않는지 본다. 예시 방(id 1), 2 민지
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SettlePhotoTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // JPEG 는 FF D8 로 시작한다. 내용은 가짜라 Claude 가짜만 읽는다
    private static final String JPEG =
            Base64.getEncoder().encodeToString(new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, 4});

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

    private ResultActions send(String image) throws Exception {
        return mvc.perform(post("/api/trips/1/expenses/photo").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"image\": \"" + image + "\" }"));
    }

    private void claudeReads(String json) {
        var reply = JSON.createObjectNode();
        reply.put("stop_reason", "end_turn");
        reply.putArray("content").addObject().put("type", "text").put("text", json);
        when(claude.send(any(), any())).thenReturn(reply);
    }

    @Test
    void 사진을_읽어_금액_종류_가게만_돌려주고_정산에는_안_적는다() throws Exception {
        claudeReads("{ \"amount\": 64000, \"kind\": \"FUEL\", \"memo\": \"GS칼텍스 가평점\" }");
        var before = mvc.perform(get("/api/trips/1/settlement").session(minji)).andReturn().getResponse()
                .getContentAsString();

        send(JPEG).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(64000))
                .andExpect(jsonPath("$.kind").value("FUEL"))
                .andExpect(jsonPath("$.memo").value("GS칼텍스 가평점"));

        var after = mvc.perform(get("/api/trips/1/settlement").session(minji)).andReturn().getResponse()
                .getContentAsString();
        assertThat(after).isEqualTo(before);
    }

    @Test
    void 사진은_JPEG_로_보내고_읽기_틀을_정해_묻는다() throws Exception {
        claudeReads("{ \"amount\": 12000, \"kind\": \"FOOD\", \"memo\": \"\" }");

        send(JPEG).andExpect(status().isOk());

        var sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), sent.capture());
        var image = sent.getValue().path("messages").get(0).path("content").get(0);
        assertThat(image.path("source").path("media_type").asString()).isEqualTo("image/jpeg");
        assertThat(image.path("source").path("data").asString()).isEqualTo(JPEG);
        var format = sent.getValue().path("output_config").path("format");
        assertThat(format.path("type").asString()).isEqualTo("json_schema");
        var kinds = format.path("schema").path("properties").path("kind").path("enum");
        assertThat(kinds).hasSize(ExpenseKind.values().length);
    }

    @Test
    void 이상한_값은_걸러_금액_0_종류_기타로() throws Exception {
        claudeReads("{ \"amount\": 999999999, \"kind\": \"CASINO\", \"memo\": \"" + "가".repeat(60) + "\" }");

        send(JPEG).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(0))
                .andExpect(jsonPath("$.kind").value("OTHER"))
                .andExpect(jsonPath("$.memo").value("가".repeat(40)));
    }

    @Test
    void 거절하면_못_읽은_것으로() throws Exception {
        var reply = JSON.createObjectNode();
        reply.put("stop_reason", "refusal");
        reply.putArray("content");
        when(claude.send(any(), any())).thenReturn(reply);

        send(JPEG).andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(0));
    }

    @Test
    void JPEG_가_아니면_부르지_않고_400() throws Exception {
        var png = Base64.getEncoder().encodeToString(new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2});

        send(png).andExpect(status().isBadRequest());
        send("%%%%").andExpect(status().isBadRequest());
        verify(claude, never()).send(any(), any());
    }

    @Test
    void 키가_없으면_503() throws Exception {
        when(claude.enabled()).thenReturn(false);

        send(JPEG).andExpect(status().isServiceUnavailable());
        verify(claude, never()).send(any(), any());
    }

    @Test
    void 방_사람이_아니면_못_보낸다() throws Exception {
        mvc.perform(post("/api/trips/1/expenses/photo").contentType(MediaType.APPLICATION_JSON)
                .content("{ \"image\": \"" + JPEG + "\" }")).andExpect(status().isUnauthorized());
    }

    @Test
    void 무엇을_샀는지와_술값을_같이_읽는다() throws Exception {
        claudeReads("""
                { "amount": 43000, "kind": "FOOD", "memo": "가평 하나로마트", "items": [
                  { "name": "삼겹살", "price": 32000, "drink": false },
                  { "name": "상추", "price": 3000, "drink": false },
                  { "name": "소주 x4", "price": 8000, "drink": true }] }
                """);

        send(JPEG).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").value("삼겹살 32,000 · 상추 3,000 · 소주 x4 8,000"))
                .andExpect(jsonPath("$.drinkAmount").value(8000));
    }

    @Test
    void 산_것이_아주_많으면_적을_수_있는_만큼만() throws Exception {
        var item = "{ \"name\": \"아주 긴 이름의 과자\", \"price\": 1000, \"drink\": false }";
        var items = String.join(",", Collections.nCopies(60, item));
        claudeReads("{ \"amount\": 60000, \"kind\": \"FOOD\", \"memo\": \"\", \"items\": [" + items + "] }");

        send(JPEG).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").value(allOf(endsWith("1,000 …"), hasLength(lessThanOrEqualTo(500)))));
    }
}
