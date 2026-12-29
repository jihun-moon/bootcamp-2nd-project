package com.tripmate.controller;

import com.tripmate.component.TripStats;
import com.tripmate.entity.VisitCount.Place;
import com.tripmate.repository.VisitCountRepository;
import com.tripmate.service.VisitService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// 소개 페이지에서 방 만들기까지 자리마다 센 수. 동시에 세는 시험이 있어 되돌리기(@Transactional) 대신 앞뒤로 비운다
@SpringBootTest
@AutoConfigureMockMvc
class VisitTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 10);

    @Autowired
    MockMvc mvc;
    @Autowired
    VisitService visitService;
    @Autowired
    VisitCountRepository visitCountRepository;
    @Autowired
    TripStats tripStats;

    @BeforeEach
    @AfterEach
    void clear() {
        visitCountRepository.deleteAll();
    }

    private int send(String place) throws Exception {
        return mvc.perform(post("/api/visits")
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"place\": " + place + " }"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void 로그인_전에도_자리마다_따로_센다() throws Exception {
        assertThat(send("\"HOME\"")).isEqualTo(204);
        assertThat(send("\"HOME\"")).isEqualTo(204);
        assertThat(send("\"DEMO\"")).isEqualTo(204);

        var today = LocalDate.now(VisitService.KOREA);
        var totals = visitService.sum(today, today);
        assertThat(totals).containsEntry(Place.HOME, 2L).containsEntry(Place.DEMO, 1L).containsEntry(Place.FILM, 0L);
    }

    @Test
    void 모르는_자리와_만든_방은_화면이_보내도_세지_않는다() throws Exception {
        assertThat(send("\"TRIP\"")).isEqualTo(400);
        assertThat(send("\"NOWHERE\"")).isEqualTo(400);
        assertThat(send("null")).isEqualTo(400);
        assertThat(visitCountRepository.count()).isZero();
    }

    @Test
    void 여럿이_한꺼번에_와도_하나도_빠지지_않는다() {
        IntStream.range(0, 80).parallel().forEach(i -> visitService.add(Place.HOME, DAY));

        assertThat(visitService.sum(DAY, DAY)).containsEntry(Place.HOME, 80L);
        assertThat(visitCountRepository.count()).isEqualTo(1);
    }

    @Test
    void 어제까지_이레를_한_줄로_남긴다() {
        for (int i = 0; i < 4; i++) visitService.add(Place.HOME, DAY.minusDays(1));
        visitService.add(Place.TRIP, DAY.minusDays(7));
        visitService.add(Place.TRIP, DAY.minusDays(8)); // 이레 밖
        visitService.add(Place.TRIP, DAY);              // 아직 안 끝난 오늘

        assertThat(tripStats.visitLine(DAY))
                .isEqualTo("이레 동안 첫 화면 4 · 영상 끝까지 0(0%) · 체험 방 0(0%) · 방 만들기 화면 0(0%) · 만든 방 1(25%)");
    }
}
