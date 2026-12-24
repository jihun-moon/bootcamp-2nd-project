package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 방장이 뺀 사람은 단톡방에 남은 옛 초대 링크로 다시 못 들어온다. 스스로 나간 사람은 다시 올 수 있다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class KickTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Test
    void 방장이_뺀_사람은_옛_초대_링크로_다시_못_들어온다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var host = trip.getMembers().stream().filter(m -> m.isHost()).findFirst().orElseThrow();
        var kicked = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();
        var code = trip.getInviteCode();
        var kickedSession = TestLogin.as(mvc, kicked.getName());

        mvc.perform(delete("/api/trips/1/members/" + kicked.getId()).session(TestLogin.as(mvc, host.getName())))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/invites/" + code).session(kickedSession)).andExpect(status().isForbidden());
    }

    @Test
    void 스스로_나간_사람은_초대_링크로_다시_들어온다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var leaver = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();
        var session = TestLogin.as(mvc, leaver.getName());

        mvc.perform(delete("/api/trips/1/members/" + leaver.getId()).session(session))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/invites/" + trip.getInviteCode()).session(session)).andExpect(status().isOk());
    }

    @Test
    void 방장이_초대_링크를_새로_만들면_옛_링크는_안_열린다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var host = trip.getMembers().stream().filter(m -> m.isHost()).findFirst().orElseThrow();
        var member = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();
        var oldCode = trip.getInviteCode();

        mvc.perform(post("/api/trips/1/invite-code").session(TestLogin.as(mvc, member.getName())))
                .andExpect(status().isForbidden());
        var body = mvc.perform(post("/api/trips/1/invite-code").session(TestLogin.as(mvc, host.getName())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var newCode = JsonMapper.builder().build().readTree(body).get("inviteCode").asString();

        assertThat(newCode).isNotEqualTo(oldCode);
        var stranger = TestLogin.as(mvc, "새친구");
        mvc.perform(post("/api/invites/" + oldCode).session(stranger)).andExpect(status().isNotFound());
        mvc.perform(post("/api/invites/" + newCode).session(stranger)).andExpect(status().isOk());
    }
}
