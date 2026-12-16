package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 대중교통으로 가는 모임: 다 답했는데 차 있는 사람이 없으면 운전은 "꼭 한 명"이 아니다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NoCarRoleTest {

    private static final String[] NAMES = {"재현", "민지", "도윤", "서연", "하준", "지우", "예린", "시우"};

    @Autowired
    MockMvc mvc;

    @Test
    void 아무도_차가_없으면_운전은_꼭_있어야_하는_칸이_아니다() throws Exception {
        mvc.perform(get("/api/trips/1/roles").session(TestLogin.as(mvc, "재현")))
                .andExpect(jsonPath("$.roles[?(@.title == '운전')].required").value(true));

        for (var i = 0; i < NAMES.length; i++) {
            mvc.perform(put("/api/trips/1/members/" + (i + 1) + "/survey").session(TestLogin.as(mvc, NAMES[i]))
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            { "activity": "BOTH", "planning": "OUTLINE", "hasCar": false, "separateDeparture": false,
                              "departure": null, "mobilityLimited": false, "avoid": [] }"""))
                    .andExpect(status().isOk());
        }

        mvc.perform(get("/api/trips/1/roles").session(TestLogin.as(mvc, "재현")))
                .andExpect(jsonPath("$.roles[?(@.title == '운전')].required").value(false))
                .andExpect(jsonPath("$.roles[?(@.title == '총무·타임라인')].required").value(true));
    }
}
