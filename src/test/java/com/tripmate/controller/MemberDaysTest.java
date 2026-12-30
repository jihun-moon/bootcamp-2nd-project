package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.Member;
import com.tripmate.repository.TripRepository;
import com.tripmate.service.SettleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 늦게 오는 사람은 오기 전날 밥값을, 일찍 가는 사람은 간 뒤 술값을 안 나눈다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberDaysTest {

    static final LocalDate START = LocalDate.now().plusDays(10);

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    SettleService settleService;

    private Member host;
    private Member late;
    private MockHttpSession hostSession;

    private void twoNightTrip() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        trip.updatePeriod(START, START.plusDays(2));
        host = trip.getMembers().stream().filter(Member::isHost).findFirst().orElseThrow();
        late = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();
        hostSession = TestLogin.as(mvc, host.getName());
    }

    private void spend(String kind, LocalDate day) throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(hostSession).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"" + kind + "\", \"amount\": 90000, \"spentOn\": \"" + day + "\" }"))
                .andExpect(status().isCreated());
    }

    private int shareOf(Member member) {
        return settleService.board(1L).balances().stream()
                .filter(b -> b.memberId().equals(member.getId())).findFirst().orElseThrow().share();
    }

    @Test
    void 늦게_온_사람은_오기_전날_쓴_밥값을_안_나눈다() throws Exception {
        twoNightTrip();
        mvc.perform(put("/api/trips/1/members/" + late.getId() + "/days").session(hostSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"arriveOn\": \"" + START.plusDays(1) + "\" }"))
                .andExpect(status().isOk());

        spend("FOOD", START);
        assertThat(shareOf(late)).isZero();

        spend("FOOD", START.plusDays(1));
        assertThat(shareOf(late)).isPositive();
    }

    @Test
    void 여행_밖의_날에_썼다고_적으면_날짜를_비워_모두_나눈다() throws Exception {
        twoNightTrip();
        late.changeDays(START.plusDays(1), null);

        // 날짜를 그대로 받으면 늦게 온 사람이 "그날 없던 사람"이 되어 몫에서 빠진다
        spend("FOOD", LocalDate.of(1999, 1, 1));
        assertThat(shareOf(late)).isPositive();
    }

    @Test
    void 숙소값은_늦게_와도_같이_나눈다() throws Exception {
        twoNightTrip();
        mvc.perform(put("/api/trips/1/members/" + late.getId() + "/days").session(hostSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"arriveOn\": \"" + START.plusDays(1) + "\" }"))
                .andExpect(status().isOk());

        spend("STAY", START);
        assertThat(shareOf(late)).isPositive();
    }

    @Test
    void 여행_날짜_밖이나_거꾸로_고르면_400() throws Exception {
        twoNightTrip();
        var url = "/api/trips/1/members/" + late.getId() + "/days";
        mvc.perform(put(url).session(hostSession).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"arriveOn\": \"" + START.minusDays(1) + "\" }"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).session(hostSession).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"arriveOn\": \"" + START.plusDays(2) + "\", \"leaveOn\": \"" + START + "\" }"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 남의_날짜는_방장만_바꾼다() throws Exception {
        twoNightTrip();
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var other = trip.getMembers().stream().filter(m -> m != host && m != late).findFirst().orElseThrow();
        mvc.perform(put("/api/trips/1/members/" + other.getId() + "/days").session(TestLogin.as(mvc, late.getName()))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"leaveOn\": \"" + START + "\" }"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 여행_날짜를_바꾸면_새_날짜_밖의_오는_날은_비운다() throws Exception {
        twoNightTrip();
        late.changeDays(START.plusDays(1), null);
        var period = "{ \"startDate\": \"" + START.plusDays(10) + "\", \"endDate\": \"" + START.plusDays(12) + "\" }";
        mvc.perform(put("/api/trips/1/period").session(TestLogin.as(mvc, host.getName()))
                .contentType(MediaType.APPLICATION_JSON).content(period)).andExpect(status().isOk());
        assertThat(late.getArriveOn()).isNull();
    }
}
