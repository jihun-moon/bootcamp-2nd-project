package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1). 1 재현(방장), 2 민지, 3 도윤
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SurveyControllerTest {

    private static final String BODY = """
            { "activity": "INDOOR", "planning": "PLANNER", "hasCar": false, "separateDeparture": true,
              "mobilityLimited": true, "avoid": ["DRIVING"], "preferences": { "DETACHED": 5, "KARAOKE": 1 } }
            """;

    @Autowired
    MockMvc mvc;

    private ResultActions save(MockHttpSession session, int memberId, String body) throws Exception {
        return mvc.perform(put("/api/trips/1/members/" + memberId + "/survey").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 저장하면_설문완료로_바뀐다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        save(minji, 2, BODY).andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences.DETACHED").value(5));

        mvc.perform(get("/api/trips/1").session(minji))
                .andExpect(jsonPath("$.members[1].surveyDone").value(true));
    }

    @Test
    void 끌리는_숙소를_저장하고_독채_점수는_그_답을_따른다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        save(minji, 2, BODY.replace("\"avoid\"", "\"stayType\": \"PRIVATE_HOUSE\", \"avoid\"")
                .replace("\"DETACHED\": 5, ", ""))
                .andExpect(jsonPath("$.stayType").value("PRIVATE_HOUSE"))
                .andExpect(jsonPath("$.preferences.DETACHED").value(5));
        save(minji, 2, BODY.replace("\"avoid\"", "\"stayType\": \"GLAMPING\", \"avoid\""))
                .andExpect(jsonPath("$.preferences.DETACHED").value(3));
    }

    @Test
    void 이동제약은_본인과_방장만_본다() throws Exception {
        save(TestLogin.as(mvc, "민지"), 2, BODY);

        mvc.perform(get("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.mobilityLimited").value(true));
        mvc.perform(get("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "재현")))
                .andExpect(jsonPath("$.mobilityLimited").value(true));
        mvc.perform(get("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "도윤")))
                .andExpect(jsonPath("$.mobilityLimited").doesNotExist());
    }

    @Test
    void 남의_설문은_쓸_수_없다() throws Exception {
        save(TestLogin.as(mvc, "민지"), 3, BODY).andExpect(status().isForbidden());
    }

    @Test
    void 점수가_1에서_5를_벗어나면_400() throws Exception {
        save(TestLogin.as(mvc, "민지"), 2, BODY.replace("\"DETACHED\": 5", "\"DETACHED\": 6"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 하고_싶은_일은_두_개까지_빼_줄_일과_겹치면_뺀다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        save(minji, 2, BODY.replace("\"avoid\"", "\"want\": [\"PHOTO\", \"DRIVING\"], \"avoid\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.want.length()").value(1))
                .andExpect(jsonPath("$.want[0]").value("PHOTO"));
        save(minji, 2, BODY.replace("\"avoid\"", "\"want\": [\"PHOTO\", \"MUSIC\", \"SHOPPING\"], \"avoid\""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 차가_없으면_운전을_맡고_싶다는_답은_뺀다() throws Exception {
        var noCar = BODY.replace("\"avoid\": [\"DRIVING\"]", "\"want\": [\"DRIVING\", \"MONEY\"]");
        save(TestLogin.as(mvc, "민지"), 2, noCar)
                .andExpect(jsonPath("$.want.length()").value(1))
                .andExpect(jsonPath("$.want[0]").value("MONEY"));
        save(TestLogin.as(mvc, "민지"), 2, noCar.replace("\"hasCar\": false", "\"hasCar\": true"))
                .andExpect(jsonPath("$.want.length()").value(2));
    }

    @Test
    void 설문에_적은_하고_싶은_것은_역할_보드에_이름과_같이_나온다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        save(minji, 2, BODY.replace("\"avoid\"", "\"wish\": \"고기는 내가 굽기\", \"avoid\""));
        mvc.perform(get("/api/trips/1/roles").session(minji))
                .andExpect(jsonPath("$.wishes.length()").value(1))
                .andExpect(jsonPath("$.wishes[0].memberId").value(2))
                .andExpect(jsonPath("$.wishes[0].wish").value("고기는 내가 굽기"));
    }

    @Test
    void 방에_없는_참여자_설문은_404() throws Exception {
        save(TestLogin.as(mvc, "민지"), 2, BODY);
        mvc.perform(get("/api/trips/1/members/999/survey").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isNotFound());
    }
}
