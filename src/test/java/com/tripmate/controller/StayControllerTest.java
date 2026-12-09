package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.LinkPreview;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1). 2 민지, 3 도윤. 링크 미리보기는 바깥 사이트에 나가지 않게 가짜로 바꾼다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StayControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    LinkPreview linkPreview;

    MockHttpSession minji;
    MockHttpSession doyun;

    @BeforeEach
    void setUp() throws Exception {
        var preview = new LinkPreview.Result("미리보기 제목", "https://img.example.com/a.jpg", "개별 바베큐가 있는 독채", 238640);
        when(linkPreview.fetch(anyString())).thenReturn(preview);
        minji = TestLogin.as(mvc, "민지");
        doyun = TestLogin.as(mvc, "도윤");
    }

    private ResultActions postStay(String body) throws Exception {
        return mvc.perform(post("/api/trips/1/stays").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long addStay(String body) throws Exception {
        var json = postStay(body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(json).get("id").asLong();
    }

    private ResultActions vote(MockHttpSession session, int memberId, Long stayId) throws Exception {
        return mvc.perform(put("/api/trips/1/votes/" + memberId).session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"stayId\": " + stayId + " }"));
    }

    @Test
    void 제목을_비우면_링크_제목과_사진을_쓴다() throws Exception {
        postStay("{ \"url\": \"https://stay.example.com/1\", \"amenities\": [\"DETACHED\", \"PRIVATE_BBQ\"] }")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("미리보기 제목"))
                .andExpect(jsonPath("$.imageUrl").value("https://img.example.com/a.jpg"))
                .andExpect(jsonPath("$.amenities", containsInAnyOrder("DETACHED", "PRIVATE_BBQ")));
    }

    @Test
    void 링크를_붙이면_소개_글에서_조건을_찾아_준다() throws Exception {
        mvc.perform(post("/api/trips/1/stays/preview").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"url\": \"https://stay.example.com/1\" }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("미리보기 제목"))
                .andExpect(jsonPath("$.amenities", containsInAnyOrder("DETACHED", "PRIVATE_BBQ")));
    }

    @Test
    void 네이버_지도_공유_글을_붙이면_링크만_저장하고_이름은_글에서() throws Exception {
        // 네이버는 미리보기를 막아 빈 값이 온다(429)
        when(linkPreview.fetch("https://naver.me/5abc")).thenReturn(LinkPreview.Result.EMPTY);
        postStay("{ \"url\": \"[네이버 지도]\\n강변 펜션\\n경기 가평군 청평면 1\\nhttps://naver.me/5abc\" }")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("강변 펜션"))
                .andExpect(jsonPath("$.url").value("https://naver.me/5abc"));
    }

    @Test
    void 방_사람이_아니면_미리보기도_못_한다() throws Exception {
        mvc.perform(post("/api/trips/1/stays/preview").session(TestLogin.as(mvc, "남"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"url\": \"https://stay.example.com/1\" }"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 제목을_적으면_그_제목을_쓴다() throws Exception {
        addStay("{ \"url\": \"https://stay.example.com/2\", \"title\": \"우리가 부르는 이름\" }");
        mvc.perform(get("/api/trips/1/stays").session(doyun))
                .andExpect(jsonPath("$.stays[0].title").value("우리가 부르는 이름"));
    }

    @Test
    void http_가_아닌_링크는_막는다() throws Exception {
        postStay("{ \"url\": \"javascript:alert(1)\" }").andExpect(status().isBadRequest());
    }

    @Test
    void 한_사람_한_표이고_다시_던지면_옮겨진다() throws Exception {
        var stayA = addStay("{ \"url\": \"https://stay.example.com/a\" }");
        var stayB = addStay("{ \"url\": \"https://stay.example.com/b\" }");

        vote(minji, 2, stayA).andExpect(status().isNoContent());
        vote(doyun, 3, stayA).andExpect(status().isNoContent());
        vote(minji, 2, stayB).andExpect(status().isNoContent());

        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stays[0].voterIds", contains(3)))
                .andExpect(jsonPath("$.stays[1].voterIds", contains(2)));

        vote(doyun, 3, null).andExpect(status().isNoContent());
        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stays[0].voterIds", empty()));
    }

    @Test
    void 남의_표는_던질_수_없다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/a\" }");
        vote(minji, 3, stayId).andExpect(status().isForbidden());
    }

    @Test
    void 다른_방_숙소에는_투표할_수_없다() throws Exception {
        vote(minji, 2, 999L).andExpect(status().isNotFound());
    }

    @Test
    void 그룹_취향은_설문의_평균과_최솟값이다() throws Exception {
        for (var row : new Object[][]{{minji, 2, 5}, {doyun, 3, 1}}) {
            mvc.perform(put("/api/trips/1/members/" + row[1] + "/survey").session((MockHttpSession) row[0])
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                              "mobilityLimited": false, "avoid": [], "preferences": { "HEATED_POOL": %d } }
                            """.formatted((int) row[2])))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.preferences.HEATED_POOL.avg").value(3.0))
                .andExpect(jsonPath("$.preferences.HEATED_POOL.min").value(1))
                .andExpect(jsonPath("$.amenities[2].label").value("온수풀"));
    }

    @Test
    void 올린_사람만_숙소_조건을_고칠_수_있다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\", \"amenities\": [\"DETACHED\"] }");

        mvc.perform(patch("/api/trips/1/stays/" + stayId).session(doyun)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amenities\": [\"HEATED_POOL\"] }"))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/api/trips/1/stays/" + stayId).session(minji)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amenities\": [\"PRIVATE_BBQ\", \"HEATED_POOL\"] }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedById").value(2))
                .andExpect(jsonPath("$.amenities", containsInAnyOrder("PRIVATE_BBQ", "HEATED_POOL")));

        mvc.perform(patch("/api/trips/1/stays/999").session(minji)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amenities\": [] }"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 숙소를_지우면_표도_같이_지워지고_남이_올린_숙소는_못_지운다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\" }");
        vote(doyun, 3, stayId).andExpect(status().isNoContent());

        mvc.perform(delete("/api/trips/1/stays/" + stayId).session(doyun))
                .andExpect(status().isForbidden());

        mvc.perform(delete("/api/trips/1/stays/" + stayId).session(minji))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stays", empty()));
    }

    @Test
    void 숙소_화면에_그룹_취향_방사형_차트가_들어간다() throws Exception {
        mvc.perform(get("/trips/1/stays").session(minji))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"pref-radar\"")));
    }
}
