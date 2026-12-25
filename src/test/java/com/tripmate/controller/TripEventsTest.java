package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.TripEvents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArraySet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 커밋 뒤에 알림이 나가는지 보려고 일부러 @Transactional 을 걸지 않는다.
// 그래서 참여자 8 의 설문이 DB 에 남는다. 남으면 "7명이 끝낸 뒤에는 아직 배정 0" 시험이 실행 차례에 따라 깨져서
// 시험마다 끝에 지운다
@SpringBootTest
@AutoConfigureMockMvc
class TripEventsTest {

    @Autowired
    MockMvc mvc;

    // 8 시우
    MockHttpSession siwoo;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void login() throws Exception {
        siwoo = TestLogin.as(mvc, "시우");
    }

    @AfterEach
    void forgetSurvey() {
        jdbc.update("delete from survey_answer where member_id = 8");
        jdbc.update("update member set survey_done = false where id = 8");
    }

    @Test
    void 저장이_커밋되면_구독자에게_알린다() throws Exception {
        var stream = mvc.perform(get("/api/trips/1/events").session(siwoo))
                .andExpect(request().asyncStarted())
                .andReturn().getResponse();

        mvc.perform(put("/api/trips/1/members/8/survey").session(siwoo).contentType(MediaType.APPLICATION_JSON).content("""
                { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                  "mobilityLimited": false, "avoid": [] }
                """)).andExpect(status().isOk());
        mvc.perform(patch("/api/trips/1/roles/assignments/8").session(siwoo).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"roleId\": 5, \"version\": null }")).andExpect(status().isOk());
        mvc.perform(patch("/api/trips/1/roles/assignments/8").session(siwoo).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"roleId\": null, \"version\": 0 }")).andExpect(status().isOk());

        assertThat(stream.getContentAsString())
                .contains(":connected")
                .contains("event:change\ndata:members")
                .contains("event:change\ndata:roles");
    }

    @Test
    void 막힌_이동은_알리지_않는다() throws Exception {
        var stream = mvc.perform(get("/api/trips/1/events").session(siwoo)).andReturn().getResponse();

        mvc.perform(patch("/api/trips/1/roles/assignments/8").session(siwoo).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"roleId\": 5, \"version\": 7 }")).andExpect(status().isConflict());

        assertThat(stream.getContentAsString()).doesNotContain("event:change");
    }

    @Autowired
    TripEvents tripEvents;

    @Test
    void 조용할_때도_ping_을_보낸다() throws Exception {
        var stream = mvc.perform(get("/api/trips/1/events").session(siwoo)).andReturn().getResponse();

        tripEvents.ping();

        assertThat(stream.getContentAsString()).contains("event:ping");
    }

    // 휴대폰을 끄거나 창을 닫은 사람이 앞에 있어도 뒤 사람은 알림을 받아야 한다
    @Test
    void 끊긴_연결이_있어도_남은_사람은_ping_을_받는다() throws Exception {
        var broken = mock(SseEmitter.class);
        doThrow(new IOException("끊긴 연결")).when(broken).send(any(SseEmitter.SseEventBuilder.class));
        doThrow(new IllegalStateException("이미 닫힌 연결")).when(broken).completeWithError(any());
        var alive = mock(SseEmitter.class);
        var emitters = Map.of(1L, new CopyOnWriteArraySet<>(List.of(broken, alive)));
        var events = new TripEvents();
        ReflectionTestUtils.setField(events, "emitters", emitters);

        events.ping();

        verify(alive).send(any(SseEmitter.SseEventBuilder.class));
        assertThat(emitters.get(1L)).containsExactly(alive);
    }

    // 한 사람이 연결을 다섯 개 넘게 열면 가장 오래된 것이 닫힌다. 그 뒤 서버가 안에서 요청을 한 번 더 돌릴 때
    // 이미 로그아웃한 사람이어도 권한 오류를 내지 않아야 로그에 가짜 오류가 안 쌓인다
    @Test
    void 로그아웃한_뒤에_알림_연결이_끝나도_오류가_안_난다() throws Exception {
        var oldest = mvc.perform(get("/api/trips/1/events").session(siwoo)).andReturn();
        for (int i = 0; i < 5; i++) mvc.perform(get("/api/trips/1/events").session(siwoo));
        mvc.perform(post("/api/logout").session(siwoo)).andExpect(status().isNoContent());

        mvc.perform(asyncDispatch(oldest)).andExpect(status().isOk());
    }

    @Test
    void 없는_방은_404() throws Exception {
        mvc.perform(get("/api/trips/999/events").session(siwoo)).andExpect(status().isNotFound());
    }
}
