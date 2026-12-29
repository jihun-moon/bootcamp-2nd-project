package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import com.tripmate.component.KakaoMapClient;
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
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 여행 코스. 예시 방(id 1): 가평 2박 3일, 방장 재현, 참여자 2 민지. 카카오맵과 AI 는 가짜
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CourseTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    KakaoMapClient map;

    @MockitoBean
    ClaudeClient claude;

    MockHttpSession jaehyun;
    MockHttpSession minji;

    @BeforeEach
    void setUp() throws Exception {
        jaehyun = TestLogin.as(mvc, "재현");
        minji = TestLogin.as(mvc, "민지");
        when(map.ready()).thenReturn(true);
        when(map.find("가평")).thenReturn(Optional.of(new KakaoMapClient.Point(127.50, 37.80)));
    }

    private static KakaoMapClient.Spot spot(int id, String name, double x, String category, String code) {
        return new KakaoMapClient.Spot("" + id, name, "경기 가평군", x, 37.80, category, code);
    }

    private void found(String word, KakaoMapClient.Spot... spots) {
        when(map.searchAround(eq(word), any())).thenReturn(List.of(spots));
    }

    private void minjiWants(String wish) throws Exception {
        mvc.perform(put("/api/trips/1/members/2/survey").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "activity": "OUTDOOR", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                          "mobilityLimited": false, "avoid": [], "wish": "%s" }""".formatted(wish)))
                .andExpect(status().isOk());
    }

    private ResultActions recommend(MockHttpSession who) throws Exception {
        return mvc.perform(post("/api/trips/1/course/recommend").session(who));
    }

    private ResultActions save(MockHttpSession who, String stops) throws Exception {
        return mvc.perform(put("/api/trips/1/course").session(who).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"stops\": " + stops + " }"));
    }

    private static String stop(int day, String name, String url) {
        return "{ \"day\": %d, \"kind\": \"PLAY\", \"name\": \"%s\", \"url\": \"%s\", \"x\": 127.5, \"y\": 37.8 }"
                .formatted(day, name, url);
    }

    @Test
    void 하고_싶은_것으로_날마다_구경할_곳을_고르고_밥집은_그날_구경에서_가까운_곳() throws Exception {
        minjiWants("수목원 산책하고 고기 먹기");
        found("수목원", spot(1, "동쪽 수목원", 127.60, "여행 > 관광,명소 > 수목원", "AT4"),
                spot(2, "수목원 식당", 127.60, "음식점 > 한식", "FD6"));
        found("레일바이크", spot(3, "서쪽 레일바이크", 127.40, "스포츠,레저 > 레일바이크", ""));
        found("맛집", spot(4, "서쪽 밥집", 127.41, "음식점", "FD6"), spot(5, "동쪽 밥집", 127.59, "음식점", "FD6"));
        found("마트", spot(6, "하나로마트", 127.51, "가정,생활 > 마트", "MT1"));

        recommend(jaehyun).andExpect(status().isOk())
                .andExpect(jsonPath("$.base").value("가평"))
                // 구경할 곳이 둘뿐이라 셋째 날 구경 칸은 빠지고, 밥집도 둘이라 셋째 날 점심이 빠진다
                .andExpect(jsonPath("$.slots[*].label", contains("점심", "구경", "장보기", "구경", "점심")))
                .andExpect(jsonPath("$.slots[*].options[0].name", contains("동쪽 밥집", "동쪽 수목원", "하나로마트",
                        "서쪽 레일바이크", "서쪽 밥집")))
                .andExpect(jsonPath("$.slots[0].options[0].why").value("동쪽 수목원에서 900m쯤"));
    }

    @Test
    void 알뜰_코스는_카페를_빼고_가까운_공원부터이며_AI_를_안_부른다() throws Exception {
        minjiWants("비싼 놀이공원");
        when(claude.enabled()).thenReturn(true);
        found("공원", spot(1, "먼 공원", 127.70, "여행 > 공원", ""), spot(2, "가까운 공원", 127.51, "여행 > 공원", ""),
                spot(3, "공원 펜션", 127.50, "여행 > 숙박 > 펜션", "AD5"));
        found("카페", spot(4, "카페", 127.51, "음식점 > 카페", "CE7"));
        found("백반", spot(5, "백반집", 127.51, "음식점 > 한식", "FD6"));

        mvc.perform(post("/api/trips/1/course/recommend?thrifty=true").session(jaehyun))
                .andExpect(jsonPath("$.slots[*].options[0].name", contains("백반집", "가까운 공원", "먼 공원")));
        verify(claude, never()).send(any(), any());
    }

    @Test
    void AI_에는_하고_싶은_것과_달만_보내고_실패하면_글의_낱말로_찾는다() throws Exception {
        minjiWants("온천 가고 싶다");
        found("온천", spot(1, "가평 온천", 127.52, "여행 > 온천", "AT4"));
        when(claude.enabled()).thenReturn(true);
        when(claude.newRequest(anyInt(), anyString())).thenAnswer(call -> JSON.createObjectNode());
        when(claude.send(any(), any())).thenThrow(new ResourceAccessException("시간 초과"));

        recommend(jaehyun).andExpect(jsonPath("$.slots[0].options[0].name").value("가평 온천"));

        var sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(claude).send(any(), sent.capture());
        assertThat(sent.getValue().toString()).contains("온천 가고 싶다").doesNotContain("민지");
    }

    @Test
    void 코스는_방장만_정하고_모두가_보며_다시_정하면_통째로_바뀐다() throws Exception {
        var one = stop(2, "전망대", "https://place.map.kakao.com/2") + "," + stop(1, "수목원", "https://place.map.kakao.com/1");
        save(minji, "[" + one + "]").andExpect(status().isForbidden());
        recommend(minji).andExpect(status().isForbidden());
        save(jaehyun, "[" + one + "]").andExpect(status().isOk());
        mvc.perform(get("/api/trips/1/course").session(minji))
                .andExpect(jsonPath("$[*].name", contains("수목원", "전망대")));

        save(jaehyun, "[" + stop(1, "박물관", "https://place.map.kakao.com/3") + "]")
                .andExpect(jsonPath("$[*].name", contains("박물관")));
        save(jaehyun, "[]").andExpect(jsonPath("$", empty()));
    }

    @Test
    void 카카오맵_장소가_아닌_주소나_닷새_뒤는_막는다() throws Exception {
        save(jaehyun, "[" + stop(1, "이상한 곳", "javascript:alert(1)") + "]").andExpect(status().isBadRequest());
        save(jaehyun, "[" + stop(1, "이상한 곳", "https://evil.example.com/1") + "]").andExpect(status().isBadRequest());
        save(jaehyun, "[" + stop(6, "먼 날", "https://place.map.kakao.com/1") + "]").andExpect(status().isBadRequest());
    }

    @Test
    void 지도가_꺼져_있으면_503() throws Exception {
        when(map.ready()).thenReturn(false);
        recommend(jaehyun).andExpect(status().isServiceUnavailable());
    }
}
