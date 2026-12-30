package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import com.tripmate.component.ClaudeClient;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.component.LinkPreview;
import com.tripmate.service.StayService;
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
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1, 가평). 2 민지, 3 도윤. 링크 미리보기와 카카오맵은 바깥에 나가지 않게 가짜로 바꾼다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StayControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    StayService stayService;

    @MockitoBean
    LinkPreview linkPreview;

    @MockitoBean
    KakaoMapClient kakaoMapClient;

    // 가짜라 기본은 꺼져 있다(enabled false). AI 채우기 시험만 켠다
    @MockitoBean
    ClaudeClient claude;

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
    void 링크가_사진을_주면_카카오맵은_부르지_않는다() throws Exception {
        mvc.perform(post("/api/trips/1/stays/preview").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"url\": \"https://stay.example.com/1\" }"))
                .andExpect(jsonPath("$.imageUrl").value("https://img.example.com/a.jpg"))
                .andExpect(jsonPath("$.photoFromMap").value(false));
        verify(kakaoMapClient, never()).findStay(any(), any());
    }

    @Test
    void 미리보기를_막는_사이트는_적은_이름으로_카카오맵_사진을_찾는다() throws Exception {
        var blocked = "https://nol.yanolja.com/stay/domestic/1";
        when(linkPreview.fetch(blocked)).thenReturn(LinkPreview.Result.EMPTY);
        when(kakaoMapClient.findStay("빌라코지", "가평"))
                .thenReturn(Optional.of(new KakaoMapClient.Stay("99", "가평 빌라코지", "경기 가평군 청평면", 127.3, 37.8)));
        when(linkPreview.fetch("https://place.map.kakao.com/99"))
                .thenReturn(new LinkPreview.Result("가평 빌라코지", "https://img.kakao.example/v.jpg", null, null));

        mvc.perform(post("/api/trips/1/stays/preview").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"url\": \"" + blocked + "\", \"title\": \"빌라코지\" }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value("https://img.kakao.example/v.jpg"))
                .andExpect(jsonPath("$.photoFromMap").value(true));

        // 미리보기 없이 바로 올려도 같은 길로 사진이 붙는다
        addStay("{ \"url\": \"" + blocked + "\", \"title\": \"빌라코지\" }");
        mvc.perform(get("/api/trips/1/stays").session(doyun))
                .andExpect(jsonPath("$.stays[0].title").value("빌라코지"))
                .andExpect(jsonPath("$.stays[0].imageUrl").value("https://img.kakao.example/v.jpg"));
    }

    @Test
    void 이름도_사진도_없으면_빈_미리보기() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(LinkPreview.Result.EMPTY);
        mvc.perform(post("/api/trips/1/stays/preview").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"url\": \"https://www.agoda.com/ko-kr/x/hotel/y.html\" }"))
                .andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(jsonPath("$.imageUrl").doesNotExist())
                .andExpect(jsonPath("$.photoFromMap").value(false));
        verify(kakaoMapClient, never()).findStay(any(), any());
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
                .andExpect(jsonPath("$.preferences.HEATED_POOL.mustCount").value(1))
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
    void 말로_적으면_AI_검색어로_지도에서_찾고_겹친_곳은_한_번만() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        aiAnswers("{ \"words\": [\"독채펜션\", \"풀빌라\"] }");
        when(kakaoMapClient.searchStays("가평 독채펜션")).thenReturn(List.of(place("8", "숲속 독채"), place("9", "강변 독채")));
        when(kakaoMapClient.searchStays("가평 풀빌라")).thenReturn(List.of(place("9", "강변 독채")));

        searchStays("바베큐 되는 조용한 독채")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.words[0]").value("독채펜션"))
                .andExpect(jsonPath("$.places.length()").value(2))
                .andExpect(jsonPath("$.places[0].url").value("https://place.map.kakao.com/8"));
    }

    @Test
    void AI_가_꺼져_있으면_적은_말의_숙소_종류로_찾는다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        when(kakaoMapClient.searchStays("가평 글램핑")).thenReturn(List.of(place("8", "별빛 글램핑")));

        searchStays("아이랑 갈 글램핑").andExpect(jsonPath("$.places[0].name").value("별빛 글램핑"));
        verify(claude, never()).send(any(), any());
    }

    @Test
    void 지도_키가_없으면_503_이고_빈_말은_400() throws Exception {
        searchStays("독채").andExpect(status().isServiceUnavailable());
        searchStays(" ").andExpect(status().isBadRequest());
    }

    @Test
    void 숙소_근처_마트를_가까운_순으로_준다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        when(kakaoMapClient.find("가평")).thenReturn(Optional.of(new KakaoMapClient.Point(127.5, 37.8)));
        when(kakaoMapClient.nearby("MT1", new KakaoMapClient.Point(127.5, 37.8)))
                .thenReturn(List.of(new KakaoMapClient.Place("1", "하나로마트", "경기 가평군", 127.51, 37.81, 820)));

        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\" }");
        mvc.perform(get("/api/trips/1/stays/nearby?kind=MART").session(minji))
                .andExpect(jsonPath("$.center").isEmpty());

        mvc.perform(put("/api/trips/1/stays/chosen").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"stayId\": " + stayId + " }"));
        mvc.perform(get("/api/trips/1/stays/nearby?kind=MART").session(minji))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.center.label").value("가평"))
                .andExpect(jsonPath("$.places[0].meters").value(820));
    }

    @Test
    void 숙소_메모는_방_사람_누구나_적고_AI_에게는_안_간다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\" }");
        mvc.perform(put("/api/trips/1/stays/" + stayId + "/memo").session(TestLogin.as(mvc, "도윤"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"memo\": \"문 비밀번호 1234*\" }"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stays[0].memo").value("문 비밀번호 1234*"));
        assertThat(stayService.board(1L).forAi().stays().get(0).memo()).isNull();
    }

    @Test
    void 후보_지도에는_지도에서_찾은_숙소만_찍는다() throws Exception {
        addStay("{ \"url\": \"https://stay.example.com/1\", \"title\": \"숲속 독채\" }");
        addStay("{ \"url\": \"https://stay.example.com/2\", \"title\": \"없는 집\" }");
        when(kakaoMapClient.findStay("숲속 독채", "가평"))
                .thenReturn(Optional.of(new KakaoMapClient.Stay("8", "숲속 독채", "경기 가평군 청평면", 127.5, 37.7)));

        mvc.perform(get("/api/trips/1/stays/map").session(minji))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].label").value("숲속 독채"))
                .andExpect(jsonPath("$[0].id").isNumber());
    }

    @Test
    void 후보_지도는_우리_차로_걸리는_시간을_알려_주고_출발_동네는_안_내보낸다() throws Exception {
        addStay("{ \"url\": \"https://stay.example.com/1\", \"title\": \"숲속 독채\" }");
        var stayPoint = new KakaoMapClient.Point(127.5, 37.7);
        var home = new KakaoMapClient.Point(126.9, 37.5);
        when(kakaoMapClient.findStay("숲속 독채", "가평"))
                .thenReturn(Optional.of(new KakaoMapClient.Stay("8", "숲속 독채", "경기 가평군 청평면", 127.5, 37.7)));
        when(kakaoMapClient.find("서울 마포구")).thenReturn(Optional.of(home));
        when(kakaoMapClient.drive(home, stayPoint)).thenReturn(Optional.of(new KakaoMapClient.Drive(62000, 4200, 0)));
        mvc.perform(put("/api/trips/1/members/3/survey").session(doyun).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "activity": "OUTDOOR", "planning": "OUTLINE", "hasCar": true, "separateDeparture": false,
                          "departure": "서울 마포구", "mobilityLimited": false, "avoid": [] }"""))
                .andExpect(status().is2xxSuccessful());

        mvc.perform(get("/api/trips/1/stays/map").session(minji))
                .andExpect(jsonPath("$[0].minutes").value(70))
                .andExpect(content().string(not(containsString("마포"))));
    }

    private ResultActions searchStays(String wish) throws Exception {
        return mvc.perform(post("/api/trips/1/stays/search").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"wish\": \"" + wish + "\" }"));
    }

    private ResultActions recommend(String body) throws Exception {
        return mvc.perform(post("/api/trips/1/stays/recommend").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // 도윤은 서울 마포구에서 차로 온다
    private void answer(MockHttpSession who, int memberId, String stayType) throws Exception {
        mvc.perform(put("/api/trips/1/members/" + memberId + "/survey").session(who)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "activity": "OUTDOOR", "planning": "OUTLINE", "hasCar": true, "separateDeparture": false,
                          "departure": "서울 마포구", "mobilityLimited": false,
                          "stayType": "%s", "preferences": { "KARAOKE": 3 } }""".formatted(stayType)))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void 추천은_끌리는_종류마다_돌아가며_고르고_다른_곳은_본_곳과_후보를_뺀다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        answer(doyun, 3, "GLAMPING");
        answer(minji, 2, "POOL_VILLA");
        addStay("{ \"url\": \"https://place.map.kakao.com/5\", \"title\": \"이미 올린 풀빌라\" }");
        when(kakaoMapClient.searchStays("가평 풀빌라")).thenReturn(List.of(
                place("5", "이미 올린 풀빌라"), place("1", "강변 풀빌라"), place("2", "달빛 풀빌라")));
        when(kakaoMapClient.searchStays("가평 글램핑")).thenReturn(List.of(
                place("3", "숲속 글램핑"), place("1", "강변 풀빌라"), place("4", "별빛 글램핑")));

        recommend("{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.picks[*].place.name", contains("숲속 글램핑", "강변 풀빌라", "달빛 풀빌라")))
                .andExpect(jsonPath("$.picks[*].type", contains("글램핑", "풀빌라", "풀빌라")))
                .andExpect(jsonPath("$.picks[0].likes").value(1))
                .andExpect(jsonPath("$.more").value(true))
                .andExpect(content().string(not(containsString("마포"))));

        recommend("""
                { "seen": ["https://place.map.kakao.com/3", "https://place.map.kakao.com/1",
                  "https://place.map.kakao.com/2"] }""")
                .andExpect(jsonPath("$.picks[*].place.name", contains("별빛 글램핑")))
                .andExpect(jsonPath("$.more").value(false));
        verify(claude, never()).send(any(), any());
    }

    @Test
    void 끌리는_종류는_많은_것부터_세고_아무_데나는_빼며_없으면_여덟_명은_단체펜션이다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        when(kakaoMapClient.searchStays("가평 단체펜션")).thenReturn(List.of(place("1", "강변 펜션")));
        answer(doyun, 3, "ANY");
        mvc.perform(get("/api/trips/1/stays").session(minji)).andExpect(jsonPath("$.stayTypes", empty()));
        recommend("{}")
                .andExpect(jsonPath("$.picks[0].place.name").value("강변 펜션"))
                .andExpect(jsonPath("$.picks[0].type").doesNotExist());

        answer(doyun, 3, "HOTEL");
        answer(minji, 2, "HOTEL");
        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stayTypes[*].label", contains("호텔·리조트")))
                .andExpect(jsonPath("$.stayTypes[0].count").value(2));
    }

    @Test
    void 종류를_묻기_전에_독채를_꼭이라고_한_설문은_독채로_센다() throws Exception {
        mvc.perform(put("/api/trips/1/members/3/survey").session(doyun).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "activity": "OUTDOOR", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                          "mobilityLimited": false, "preferences": { "DETACHED": 5 } }"""))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stayTypes[*].label", contains("독채")));
    }

    @Test
    void 종류를_고르면_그_종류만_추천한다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(true);
        answer(doyun, 3, "GLAMPING");
        when(kakaoMapClient.searchStays("가평 풀빌라")).thenReturn(List.of(place("1", "강변 풀빌라")));
        when(kakaoMapClient.searchStays("가평 글램핑")).thenReturn(List.of(place("2", "숲속 글램핑")));

        recommend("{ \"type\": \"POOL_VILLA\" }")
                .andExpect(jsonPath("$.picks[*].place.name", contains("강변 풀빌라")));
        recommend("{ \"type\": \"CASTLE\" }").andExpect(status().isBadRequest());
    }

    private ResultActions patchStay(long stayId, String body) throws Exception {
        return mvc.perform(patch("/api/trips/1/stays/" + stayId).session(minji)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 추가_요금은_올릴_때와_나중에_적고_조건과_서로_지우지_않는다() throws Exception {
        var stayId = addStay("""
                { "url": "https://stay.example.com/1", "price": 370000, "basePeople": 6, "extraPrice": 20000,
                  "amenities": ["DETACHED"] }""");
        mvc.perform(get("/api/trips/1/stays").session(doyun))
                .andExpect(jsonPath("$.stays[0].basePeople").value(6))
                .andExpect(jsonPath("$.stays[0].extraPrice").value(20000));

        patchStay(stayId, "{ \"fee\": { \"price\": 300000, \"basePeople\": 4, \"extraPrice\": 15000 } }")
                .andExpect(status().is2xxSuccessful());
        patchStay(stayId, "{ \"amenities\": [\"KARAOKE\"] }").andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/trips/1/stays").session(doyun))
                .andExpect(jsonPath("$.stays[0].price").value(300000))
                .andExpect(jsonPath("$.stays[0].basePeople").value(4))
                .andExpect(jsonPath("$.stays[0].amenities", contains("KARAOKE")));

        patchStay(stayId, "{ \"fee\": { \"price\": -1 } }").andExpect(status().isBadRequest());
        patchStay(stayId, "{ \"fee\": { \"price\": 1, \"basePeople\": 0 } }").andExpect(status().isBadRequest());
    }

    @Test
    void 추천은_방_사람만_받는다() throws Exception {
        mvc.perform(post("/api/trips/1/stays/recommend").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
        recommend("{ \"seen\": [\" \"] }").andExpect(status().isBadRequest());
    }

    private static KakaoMapClient.Place place(String id, String name) {
        return new KakaoMapClient.Place(id, name, "경기 가평군", 127.5, 37.8, null);
    }

    @Test
    void 올린_사람이_나가도_방장은_숙소를_고치고_지울_수_있다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\" }");
        mvc.perform(delete("/api/trips/1/members/2").session(minji)).andExpect(status().isNoContent());
        var jaehyun = TestLogin.as(mvc, "재현");

        mvc.perform(patch("/api/trips/1/stays/" + stayId).session(doyun)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amenities\": [] }"))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/api/trips/1/stays/" + stayId).session(jaehyun)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amenities\": [\"HEATED_POOL\"] }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amenities", containsInAnyOrder("HEATED_POOL")));

        mvc.perform(delete("/api/trips/1/stays/" + stayId).session(jaehyun))
                .andExpect(status().isNoContent());
    }

    @Test
    void 숙소_화면에_그룹_취향_방사형_차트가_들어간다() throws Exception {
        mvc.perform(get("/trips/1/stays").session(minji))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"pref-radar\"")));
    }

    @Test
    void 방장이_숙소를_결정하면_투표가_마감되고_방장만_결정할_수_있다() throws Exception {
        var stayId = addStay("{ \"url\": \"https://stay.example.com/1\" }");
        var jaehyun = TestLogin.as(mvc, "재현");

        mvc.perform(put("/api/trips/1/stays/chosen").session(minji)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"stayId\": " + stayId + " }"))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/trips/1/stays/chosen").session(jaehyun)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"stayId\": " + stayId + " }"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/trips/1/stays").session(minji))
                .andExpect(jsonPath("$.stays[0].chosen").value(true));

        vote(doyun, 3, stayId).andExpect(status().isConflict());

        mvc.perform(put("/api/trips/1/stays/chosen").session(jaehyun)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"stayId\": null }"))
                .andExpect(status().isNoContent());

        vote(doyun, 3, stayId).andExpect(status().isNoContent());
    }

    // 낱말 찾기로는 못 찾는 글: 값은 링크 구조화 데이터에 없고, "숯불 자리"는 바베큐 낱말이 아니다
    private static final String QUIET_HINTS = "1박 198,000원부터. 마당에 숯불 자리가 있어 고기를 구워 먹을 수 있어요";

    private void aiAnswers(String json) {
        when(claude.enabled()).thenReturn(true);
        when(claude.newRequest(anyInt(), anyString())).thenAnswer(call -> JsonMapper.builder().build()
                .createObjectNode().put("max_tokens", call.<Integer>getArgument(0)));
        var reply = JsonMapper.builder().build().createObjectNode().put("stop_reason", "end_turn");
        reply.putArray("content").addObject().put("type", "text").put("text", json);
        when(claude.send(any(), any())).thenReturn(reply);
    }

    private ResultActions preview() throws Exception {
        return mvc.perform(post("/api/trips/1/stays/preview").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"url\": \"https://stay.example.com/quiet\" }"));
    }

    @Test
    void 링크가_값과_조건을_못_주면_AI가_소개_글을_읽고_채운다() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(new LinkPreview.Result("숲속집", null, QUIET_HINTS, null));
        aiAnswers("{ \"price\": 198000, \"amenities\": [\"PRIVATE_BBQ\"] }");

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(198000))
                .andExpect(jsonPath("$.amenities", contains("PRIVATE_BBQ")))
                .andExpect(jsonPath("$.aiFilled").value(true));
    }

    @Test
    void AI가_글에_없는_값을_말하면_버린다() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(new LinkPreview.Result("숲속집", null, QUIET_HINTS, null));
        aiAnswers("{ \"price\": 250000, \"amenities\": [] }");

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.price").doesNotExist())
                .andExpect(jsonPath("$.amenities", empty()))
                .andExpect(jsonPath("$.aiFilled").value(false));
    }

    @Test
    void 링크에서_값과_조건을_다_찾으면_AI를_부르지_않는다() throws Exception {
        aiAnswers("{ \"price\": 1, \"amenities\": [] }");

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(238640))
                .andExpect(jsonPath("$.aiFilled").value(false));
        verify(claude, never()).send(any(), any());
    }

    @Test
    void AI가_실패해도_링크에서_찾은_그대로_준다() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(new LinkPreview.Result("숲속집", null, QUIET_HINTS, null));
        aiAnswers("{}");
        when(claude.send(any(), any())).thenThrow(new ResourceAccessException("시간 초과"));

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("숲속집"))
                .andExpect(jsonPath("$.aiFilled").value(false));
    }

    @Test
    void 방을_새로_만들어도_한_사람이_링크를_읽는_횟수는_이어서_센다() throws Exception {
        when(linkPreview.fetch(anyString())).thenReturn(LinkPreview.Result.EMPTY);
        var api = new TestApi(mvc);
        var someone = TestLogin.as(mvc, "링크만 읽는 사람");
        var link = "{ \"url\": \"https://stay.example.com/1\" }";

        var firstRoom = "/api/trips/" + newRoom(api, someone);
        for (int i = 0; i < 30; i++) api.call(post(firstRoom + "/stays/preview").session(someone), link, 200);
        api.call(delete(firstRoom).session(someone), null, 204);

        var secondRoom = "/api/trips/" + newRoom(api, someone);
        for (int i = 0; i < 30; i++) api.call(post(secondRoom + "/stays/preview").session(someone), link, 200);
        api.call(post(secondRoom + "/stays/preview").session(someone), link, 429);
    }

    private static long newRoom(TestApi api, MockHttpSession host) throws Exception {
        return api.call(post("/api/trips").session(host), "{ \"title\": \"새 방\" }", 201).get("id").asLong();
    }

    @Test
    void 같은_링크는_한_번만_올라간다() throws Exception {
        var body = "{ \"title\": \"숲속 펜션\", \"url\": \"https://example.com/same-stay\", \"tags\": [] }";
        postStay(body).andExpect(status().isCreated());
        postStay(body).andExpect(status().isConflict());
    }
}
