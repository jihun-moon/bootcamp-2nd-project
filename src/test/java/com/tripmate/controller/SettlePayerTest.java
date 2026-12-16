package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.repository.TripRepository;
import com.tripmate.service.SettleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 총무가 영수증을 모아 적거나, 앱을 안 여는 친구가 낸 돈을 적는 길
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SettlePayerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    SettleService settleService;

    @Test
    void 방장은_남이_낸_돈을_그_사람_이름으로_적는다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var host = trip.getMembers().stream().filter(m -> m.isHost()).findFirst().orElseThrow();
        var friend = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();

        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, host.getName()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"FOOD\", \"amount\": 54000, \"payerId\": " + friend.getId() + " }"))
                .andExpect(status().isCreated());

        var line = settleService.board(1L).lines().stream().filter(l -> l.amount() == 54000).findFirst().orElseThrow();
        assertThat(line.payerId()).isEqualTo(friend.getId());
    }

    @Test
    void 방장도_총무도_아니면_남_이름으로_못_적는다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var recorders = settleService.board(1L).recorderIds();
        var plain = trip.getMembers().stream().filter(m -> !recorders.contains(m.getId())).findFirst().orElseThrow();
        var other = trip.getMembers().stream().filter(m -> m != plain).findFirst().orElseThrow();

        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, plain.getName()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"FOOD\", \"amount\": 54000, \"payerId\": " + other.getId() + " }"))
                .andExpect(status().isForbidden());
    }
}
