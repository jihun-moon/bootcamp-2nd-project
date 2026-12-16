package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.Member;
import com.tripmate.repository.TripRepository;
import com.tripmate.service.TripService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 링크를 안 누르는 할머니·아이를 방장이 이름만 넣는 길
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NameOnlyMemberTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    TripService tripService;

    private Member host() {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        return trip.getMembers().stream().filter(Member::isHost).findFirst().orElseThrow();
    }

    @Test
    void 방장은_이름만_넣고_돈은_같이_나누되_설문_수에서는_빠진다() throws Exception {
        var before = tripRepository.findWithMembersById(1L).orElseThrow();
        var everyone = before.getMembers().size();
        var appMembers = before.getAppMembers().size();

        mvc.perform(post("/api/trips/1/members").session(TestLogin.as(mvc, host().getName()))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"할머니\" }"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.members[?(@.name == '할머니')].nameOnly").value(true));

        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        assertThat(trip.getMembers()).hasSize(everyone + 1);
        assertThat(trip.getAppMembers()).hasSize(appMembers);
    }

    @Test
    void 방장이_아니면_이름만_넣지_못한다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var friend = trip.getMembers().stream().filter(m -> !m.isHost()).findFirst().orElseThrow();

        mvc.perform(post("/api/trips/1/members").session(TestLogin.as(mvc, friend.getName()))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"할머니\" }"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 빈_이름은_넣지_못한다() throws Exception {
        mvc.perform(post("/api/trips/1/members").session(TestLogin.as(mvc, host().getName()))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"  \" }"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 이름만_넣은_사람에게는_방장을_넘기지_못한다() throws Exception {
        var session = TestLogin.as(mvc, host().getName());
        mvc.perform(post("/api/trips/1/members").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"name\": \"막내\" }"))
                .andExpect(status().isCreated());
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var kid = trip.getMembers().stream().filter(Member::isNameOnly).findFirst().orElseThrow();

        mvc.perform(put("/api/trips/1/host").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"memberId\": " + kid.getId() + " }"))
                .andExpect(status().isBadRequest());
    }
}
