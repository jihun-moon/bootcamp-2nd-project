package com.tripmate.controller;

import com.tripmate.TestLogin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 장보기에 직접 더한 줄. 예시 방(id 1): 8명, 방장 재현, 민지, 도윤
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ShoppingExtraTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;

    MockHttpSession jaehyun;
    MockHttpSession minji;
    MockHttpSession doyun;

    @BeforeEach
    void setUp() throws Exception {
        jaehyun = TestLogin.as(mvc, "재현");
        minji = TestLogin.as(mvc, "민지");
        doyun = TestLogin.as(mvc, "도윤");
    }

    private ResultActions add(MockHttpSession who, String body) throws Exception {
        return mvc.perform(post("/api/trips/1/shopping/extras").session(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // 민지가 "마시멜로"를 더하고 그 줄의 id 를 돌려준다
    private long addMarshmallow() throws Exception {
        var body = add(minji, "{ \"label\": \"  마시멜로 \", \"quantity\": \"2봉\", \"bring\": false }")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).path("extras").get(0).path("id").asLong();
    }

    private ResultActions claim(MockHttpSession who, long id, Integer amount) throws Exception {
        return mvc.perform(put("/api/trips/1/shopping/extras/" + id).session(who)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": " + amount + " }"));
    }

    @Test
    void 누구나_목록에_없는_것을_더하면_직접_더한_것으로_붙는다() throws Exception {
        addMarshmallow();

        mvc.perform(get("/api/trips/1/shopping").session(doyun))
                .andExpect(jsonPath("$.extras", hasSize(1)))
                .andExpect(jsonPath("$.extras[0].label").value("마시멜로"))
                .andExpect(jsonPath("$.extras[0].quantity").value("2봉"))
                .andExpect(jsonPath("$.extras[0].group").value("직접 더한 것"))
                .andExpect(jsonPath("$.extras[0].buyerId").doesNotExist());
    }

    @Test
    void 쓴_돈을_적으면_장보기_합계와_정산에_모두_똑같이_들어간다() throws Exception {
        var id = addMarshmallow();

        claim(doyun, id, null).andExpect(status().isOk()).andExpect(jsonPath("$.extras[0].buyerName").value("도윤"));
        claim(doyun, id, 16000)
                .andExpect(jsonPath("$.spent").value(16000))
                .andExpect(jsonPath("$.perPerson").value(2000));

        mvc.perform(get("/api/trips/1/settlement").session(minji))
                .andExpect(jsonPath("$.lines[*].label", hasItem("장보기 · 마시멜로")))
                .andExpect(jsonPath("$.total").value(16000));
    }

    @Test
    void 남이_맡은_줄은_409_맡은_사람과_방장만_내려놓는다() throws Exception {
        var id = addMarshmallow();
        claim(doyun, id, null);

        claim(minji, id, null).andExpect(status().isConflict());
        mvc.perform(delete("/api/trips/1/shopping/extras/" + id + "/claim").session(minji))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/trips/1/shopping/extras/" + id + "/claim").session(jaehyun))
                .andExpect(jsonPath("$.extras[0].buyerId").doesNotExist());
    }

    @Test
    void 챙겨_갈_것은_쓴_돈을_받지_않는다() throws Exception {
        var body = add(minji, "{ \"label\": \"튜브\", \"bring\": true }").andReturn().getResponse().getContentAsString();
        var id = JSON.readTree(body).path("extras").get(0).path("id").asLong();

        claim(doyun, id, 30000).andExpect(jsonPath("$.extras[0].amount").doesNotExist())
                .andExpect(jsonPath("$.spent").value(0));
    }

    @Test
    void 줄은_더한_사람과_방장만_빼고_누가_맡았으면_못_뺀다() throws Exception {
        var id = addMarshmallow();

        mvc.perform(delete("/api/trips/1/shopping/extras/" + id).session(doyun)).andExpect(status().isForbidden());
        claim(doyun, id, null);
        mvc.perform(delete("/api/trips/1/shopping/extras/" + id).session(minji)).andExpect(status().isConflict());
        claim(doyun, id, null);
        mvc.perform(delete("/api/trips/1/shopping/extras/" + id + "/claim").session(doyun));
        mvc.perform(delete("/api/trips/1/shopping/extras/" + id).session(jaehyun))
                .andExpect(status().isOk()).andExpect(jsonPath("$.extras", hasSize(0)));
    }

    @Test
    void 이름이_비거나_20자를_넘으면_400_30줄을_넘으면_409() throws Exception {
        add(minji, "{ \"label\": \" \", \"bring\": false }").andExpect(status().isBadRequest());
        add(minji, "{ \"label\": \"" + "가".repeat(21) + "\", \"bring\": false }").andExpect(status().isBadRequest());

        for (int i = 0; i < 30; i++) {
            add(minji, "{ \"label\": \"줄" + i + "\", \"bring\": false }").andExpect(status().isCreated());
        }
        add(minji, "{ \"label\": \"한 줄 더\", \"bring\": false }").andExpect(status().isConflict());
    }

    @Test
    void 직접_더한_줄이_있어도_방을_지울_수_있다() throws Exception {
        var id = addMarshmallow();
        claim(doyun, id, 16000);

        mvc.perform(delete("/api/trips/1").session(jaehyun)).andExpect(status().isNoContent());
    }

    @Test
    void 다른_방의_줄_번호로는_못_고친다() throws Exception {
        claim(minji, 999_999, null).andExpect(status().isNotFound());
    }

    @Test
    void 목록에_이미_있는_이름은_또_못_더한다() throws Exception {
        addMarshmallow();
        add(doyun, "{ \"label\": \"마시멜로\", \"bring\": false }").andExpect(status().isConflict());
        add(doyun, "{ \"label\": \"소주\", \"bring\": false }").andExpect(status().isConflict());
    }

    @Test
    void 뺀_기본_줄과_같은_이름을_더하면_그_줄이_돌아온다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/removed/SOJU").session(minji)).andExpect(status().isOk());
        add(doyun, "{ \"label\": \"소주\", \"bring\": false, \"mine\": true }").andExpect(status().isCreated())
                .andExpect(jsonPath("$.extras").isEmpty())
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].buyerName", hasItem("도윤")));
    }
}
