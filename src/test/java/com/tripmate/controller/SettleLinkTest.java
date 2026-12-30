package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.dto.SettleDto;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 정산 받는 링크(/s/{code}). 예시 방(id 1) 8명, 재현(방장)이 숙소 480,000 을 냈다 → 나머지 7명이 재현에게 60,000 씩
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SettleLinkTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    private String code(String who) throws Exception {
        var body = mvc.perform(put("/api/trips/1/settlement/link").session(TestLogin.as(mvc, who)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("code").asString();
    }

    private void stay() throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "재현"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"STAY\", \"memo\": \"숲속 독채\", \"amount\": 480000 }"))
                .andExpect(status().isCreated());
    }

    @Test
    void 방_사람_누가_불러도_같은_코드이고_추측할_수_없는_길이다() throws Exception {
        var first = code("민지");
        assertThat(code("재현")).isEqualTo(first);
        assertThat(first).hasSize(22).matches("[A-Za-z0-9_-]+");
        mvc.perform(put("/api/trips/1/settlement/link").session(TestLogin.as(mvc, "남")))
                .andExpect(status().isNotFound());
    }

    @Test
    void 로그인_없이_누가_누구에게_얼마만_보인다() throws Exception {
        stay();
        var code = code("민지");
        mvc.perform(get("/s/" + code))   // 세션 없음
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("60,000원")))
                .andExpect(content().string(containsString("숲속 독채")))
                .andExpect(content().string(containsString("noindex")))
                // 방에 들어오는 초대 코드는 이 화면에 없다(정산 링크로 방에 들어올 수 없게)
                .andExpect(content().string(not(containsString("/join/"))));
    }

    @Test
    void 회비를_걷는_중에는_미리보기에_정산이_나왔다고_안_쓴다() throws Exception {
        stay();
        mvc.perform(get("/s/" + code("민지"))).andExpect(content().string(containsString("정산 나왔어요")));

        mvc.perform(put("/api/trips/1/dues").session(TestLogin.as(mvc, "재현")).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"amount\": 100000, \"collectorId\": 3 }")).andExpect(status().isOk());
        mvc.perform(get("/s/" + code("민지")))
                .andExpect(content().string(containsString("content=\"회비를 걷는 중이에요\"")))
                .andExpect(content().string(not(containsString("정산 나왔어요"))));
    }

    @Test
    void 회비만_걷고_적은_돈이_없으면_정산이_끝났다고_안_쓴다() throws Exception {
        var host = TestLogin.as(mvc, "재현");
        mvc.perform(put("/api/trips/1/dues").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"amount\": 100000, \"collectorId\": 3 }")).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/dues/paid/2").session(host)).andExpect(status().isOk());
        var today = LocalDate.now();
        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today.minusDays(3), today.minusDays(1));

        mvc.perform(get("/s/" + code("민지")))
                .andExpect(content().string(containsString("content=\"아직 적은 돈이 없어요\"")))
                .andExpect(content().string(containsString("<span>아직 적은 돈이 없어요.</span>")))
                .andExpect(content().string(not(containsString("정산 나왔어요"))))
                .andExpect(content().string(not(containsString("이번 여행 정산 끝"))));
    }

    @Test
    void 날짜는_다른_화면처럼_요일과_박_수까지() {
        assertThat(shared(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 17)).period())
                .isEqualTo("1월 15일(금) ~ 17일(일) · 2박 3일");
        assertThat(shared(LocalDate.of(2027, 1, 30), LocalDate.of(2027, 2, 1)).period())
                .isEqualTo("1월 30일(토) ~ 2월 1일(월) · 2박 3일");
        assertThat(shared(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 15)).period()).isEqualTo("1월 15일(금) 당일");
        assertThat(shared(null, null).period()).isNull();
    }

    private static SettleDto.Shared shared(LocalDate start, LocalDate end) {
        return new SettleDto.Shared(1L, "방", null, start, end, 0, List.of(), List.of(), List.of(), false);
    }

    @Test
    void 방장이_사람을_빼면_옛_정산_링크는_안_열리고_새_링크가_생긴다() throws Exception {
        var old = code("민지");
        mvc.perform(delete("/api/trips/1/members/2").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/s/" + old)).andExpect(status().isNotFound());

        var renewed = code("재현");
        assertThat(renewed).isNotEqualTo(old);
        mvc.perform(get("/s/" + renewed)).andExpect(status().isOk());
    }

    @Test
    void 틀린_코드와_지운_방은_404() throws Exception {
        mvc.perform(get("/s/AAAAAAAAAAAAAAAAAAAAAA")).andExpect(status().isNotFound());
        var code = code("민지");
        mvc.perform(delete("/api/trips/1").session(TestLogin.as(mvc, "재현"))).andExpect(status().isNoContent());
        mvc.perform(get("/s/" + code)).andExpect(status().isNotFound());
    }
}
