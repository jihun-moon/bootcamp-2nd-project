package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.TripCleanup;
import com.tripmate.entity.Member;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 탈퇴, 끝난 지 오래된 방 지우기, 개인정보처리방침 화면. 예시 방(id 1): 1 재현(방장), 2 민지, 3 도윤 ... 8명
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WithdrawTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    TripRepository tripRepository;
    @Autowired
    TripCleanup tripCleanup;

    private long newTrip(MockHttpSession who) throws Exception {
        var body = mvc.perform(post("/api/trips").session(who).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"title\": \"혼자 가는 방\", \"destination\": \"강릉\" }"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("id").asLong();
    }

    @Test
    void 탈퇴하면_같이_있던_방에서_나가고_이름만_남는다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        mvc.perform(put("/api/trips/1/members/2/pay-link").session(minji)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"payLink\": \"minji\" }"))
                .andExpect(status().isOk());

        mvc.perform(delete("/api/me").session(minji)).andExpect(status().isNoContent());

        var seat = memberRepository.findById(2L).orElseThrow();
        assertThat(seat.getName()).isEqualTo("민지");
        assertThat(seat.isDeparted()).isTrue();
        assertThat(seat.getUser()).isNull();
        assertThat(seat.getPayLink()).isNull();
        mvc.perform(get("/api/me").session(minji)).andExpect(status().isUnauthorized());
    }

    @Test
    void 방장이_탈퇴하면_남은_사람에게_방장이_넘어간다() throws Exception {
        mvc.perform(delete("/api/me").session(TestLogin.as(mvc, "재현"))).andExpect(status().isNoContent());

        var hosts = tripRepository.findById(1L).orElseThrow().getMembers().stream().filter(Member::isHost).toList();
        assertThat(hosts).hasSize(1);
        assertThat(hosts.get(0).getName()).isNotEqualTo("재현");
    }

    @Test
    void 혼자_있던_방은_탈퇴하면_지워진다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        var tripId = newTrip(minji);

        mvc.perform(delete("/api/me").session(minji)).andExpect(status().isNoContent());

        assertThat(tripRepository.findById(tripId)).isEmpty();
        assertThat(tripRepository.findById(1L)).isPresent();
    }

    @Test
    void 끝난_지_1년_지난_방만_저절로_지운다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        var oldTrip = newTrip(minji);
        var lastYear = LocalDate.now().minusYears(1).minusDays(3);
        mvc.perform(put("/api/trips/" + oldTrip + "/period").session(minji).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"startDate\": \"" + lastYear.minusDays(1) + "\", \"endDate\": \"" + lastYear + "\" }"))
                .andExpect(status().isOk());
        var recentTrip = newTrip(minji);

        tripCleanup.deleteOldTrips();

        assertThat(tripRepository.findById(oldTrip)).isEmpty();
        assertThat(tripRepository.findById(recentTrip)).isPresent();
        assertThat(tripRepository.findById(1L)).isPresent();
    }

    @Test
    void 개인정보처리방침과_이용약관은_로그인_없이_열린다() throws Exception {
        mvc.perform(get("/privacy")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("밖으로 보내는 것")));
        mvc.perform(get("/terms")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("돈은 TripMate 를 거치지 않아요")));
    }
}
