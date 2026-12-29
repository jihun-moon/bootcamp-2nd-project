package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.DrinkLevel;
import com.tripmate.entity.ShoppingItem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1): 8명, 2박 3일. 방장 재현(1), 민지(2), 도윤(3)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ShoppingTest {

    @Autowired
    MockMvc mvc;

    private ResultActions claim(MockHttpSession session, String item, Integer amount) throws Exception {
        return mvc.perform(put("/api/trips/1/shopping/items/" + item).session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{ \"amount\": " + amount + " }"));
    }

    @Test
    void 며칠을_가도_고기와_아침은_한_번으로_센다() throws Exception {
        // 삼겹 8 × 300g × 0.7 = 1,680g → 1.7kg, 목살은 모두 2.4kg 에서 뺀 700g, 소주 8 × 0.7 = 5.6 → 6병, 물은 2박
        mvc.perform(get("/api/trips/1/shopping").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.people").value(8))
                .andExpect(jsonPath("$.nights").value(2))
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].quantity").value(hasItem("1.7kg")))
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_NECK')].quantity").value(hasItem("700g")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].quantity").value(hasItem("6병")))
                .andExpect(jsonPath("$.items[?(@.key == 'BEER')].quantity").value(hasItem("16캔")))
                .andExpect(jsonPath("$.items[?(@.key == 'CHARCOAL')].quantity").value(hasItem("2봉")))
                .andExpect(jsonPath("$.items[?(@.key == 'RICE')].quantity").value(hasItem("8개")))
                .andExpect(jsonPath("$.items[?(@.key == 'WATER')].quantity").value(hasItem("8병")));
    }

    private ResultActions savePlan(String body) throws Exception {
        return mvc.perform(put("/api/trips/1/shopping/plan").session(TestLogin.as(mvc, "민지"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 고기를_두_번_굽는다고_하면_고기와_숯과_술이_두_배가_되고_여행보다_많이는_안_센다() throws Exception {
        savePlan("{ \"bbqMeals\": 2 }").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].quantity").value(hasItem("3.4kg")))
                .andExpect(jsonPath("$.items[?(@.key == 'CHARCOAL')].quantity").value(hasItem("4봉")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].quantity").value(hasItem("12병")))
                .andExpect(jsonPath("$.items[?(@.key == 'RICE')].quantity").value(hasItem("8개")));
        savePlan("{ \"bbqMeals\": 9, \"breakfasts\": 9 }")
                .andExpect(jsonPath("$.bbqMeals").value(3)).andExpect(jsonPath("$.breakfasts").value(2));
    }

    @Test
    void 다_사_먹는_여행이면_고기와_아침과_젓가락은_빠지고_술과_물은_남는다() throws Exception {
        savePlan("{ \"bbqMeals\": 0, \"breakfasts\": 0 }").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].key").value(not(hasItem("PORK_BELLY"))))
                .andExpect(jsonPath("$.items[*].key").value(not(hasItem("CHARCOAL"))))
                .andExpect(jsonPath("$.items[*].key").value(not(hasItem("RICE"))))
                .andExpect(jsonPath("$.items[*].key").value(not(hasItem("CHOPSTICKS"))))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].quantity").value(hasItem("6병")))
                .andExpect(jsonPath("$.items[*].key").value(hasItem("WATER")));
    }

    @Test
    void 혼자여도_삼겹살과_목살을_더하면_1인_고기와_같다() {
        var alone = new ShoppingItem.Basis(1, 0, 1, 1, 1, 300, DrinkLevel.NORMAL, false);
        assertThat(ShoppingItem.PORK_BELLY.quantity(alone)).isEqualTo("200g");
        assertThat(ShoppingItem.PORK_NECK.quantity(alone)).isEqualTo("100g");
    }

    @Test
    void 누구나_술_안_마시는_사람과_고기_양을_고치면_다시_센다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/plan").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"drinkers\": 0, \"meatGrams\": 250 }"))
                .andExpect(status().isOk())
                // 8 × 250 × 0.7 = 1,400g, 술 마시는 사람이 없으면 술 줄은 빠진다
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].quantity").value(hasItem("1.4kg")))
                .andExpect(jsonPath("$.items[*].key").value(not(hasItem("SOJU"))));
        mvc.perform(put("/api/trips/1/shopping/plan").session(TestLogin.as(mvc, "재현"))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"drinkers\": 3, \"meatGrams\": 900 }"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 내가_살게를_누르면_맡고_남이_맡은_줄은_409_쓴_돈은_1인_몫으로() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        claim(minji, "PORK_BELLY", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].buyerName").value(hasItem("민지")));
        claim(TestLogin.as(mvc, "도윤"), "PORK_BELLY", null).andExpect(status().isConflict());

        // 산 뒤 52,000원을 적으면 합계 52,000, 1인 6,500
        claim(minji, "PORK_BELLY", 52000)
                .andExpect(jsonPath("$.spent").value(52000))
                .andExpect(jsonPath("$.perPerson").value(6500));
        claim(minji, "PORK_BELLY", -1).andExpect(status().isBadRequest());
    }

    @Test
    void 내려놓기는_맡은_사람이나_방장만() throws Exception {
        claim(TestLogin.as(mvc, "민지"), "CHARCOAL", null).andExpect(status().isOk());
        mvc.perform(delete("/api/trips/1/shopping/items/CHARCOAL").session(TestLogin.as(mvc, "도윤")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/trips/1/shopping/items/CHARCOAL").session(TestLogin.as(mvc, "재현")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.key == 'CHARCOAL')].buyerName").value(hasItem((Object) null)));
        mvc.perform(get("/api/trips/1/shopping/items/NOPE").session(TestLogin.as(mvc, "민지")))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void 챙겨_갈_것은_내가_챙길게로_맡고_돈은_안_든다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        mvc.perform(get("/api/trips/1/shopping").session(minji))
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].bring").value(hasItem(true)))
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].quantity").value(hasItem("1개")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].bring").value(hasItem(false)));
        claim(minji, "SPEAKER", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].buyerName").value(hasItem("민지")))
                .andExpect(jsonPath("$.spent").value(0));
        claim(TestLogin.as(mvc, "도윤"), "SPEAKER", null).andExpect(status().isConflict());
    }

    @Test
    void 필요_없는_기본_줄은_누구나_빼고_다시_넣는다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/removed/SOJU").session(TestLogin.as(mvc, "하준")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')]").isEmpty())
                .andExpect(jsonPath("$.removed[0].label").value("소주"));

        mvc.perform(delete("/api/trips/1/shopping/removed/SOJU").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')]").isNotEmpty())
                .andExpect(jsonPath("$.removed").isEmpty());
    }

    @Test
    void 누가_맡은_기본_줄은_못_뺀다() throws Exception {
        claim(TestLogin.as(mvc, "민지"), "SOJU", null).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/shopping/removed/SOJU").session(TestLogin.as(mvc, "하준")))
                .andExpect(status().isConflict());
    }

    @Test
    void 고기_양만_고치면_술_마시는_사람_수는_그대로다() throws Exception {
        var host = TestLogin.as(mvc, "재현");
        mvc.perform(put("/api/trips/1/shopping/plan").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"drinkers\": 3 }")).andExpect(jsonPath("$.drinkers").value(3));
        mvc.perform(put("/api/trips/1/shopping/plan").session(host).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"meatGrams\": 400 }"))
                .andExpect(jsonPath("$.drinkers").value(3)).andExpect(jsonPath("$.meatGrams").value(400));
    }

    @Test
    void 목살을_빼면_그만큼_삼겹살로_산다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/removed/PORK_NECK").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.items[?(@.key == 'PORK_BELLY')].quantity").value(hasItem("2.4kg")));
    }

    @Test
    void 술을_가볍게로_고르면_반만_산다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/plan").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"drinkLevel\": \"LIGHT\" }"))
                .andExpect(jsonPath("$.drinkLevel").value("LIGHT"))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].quantity").value(hasItem("3병")))
                .andExpect(jsonPath("$.items[?(@.key == 'BEER')].quantity").value(hasItem("8캔")));
    }

    @Test
    void 챙겼어요를_누르면_내가_맡은_것이_되고_내려놓으면_표시도_지워진다() throws Exception {
        var minji = TestLogin.as(mvc, "민지");
        mvc.perform(put("/api/trips/1/shopping/checked/SPEAKER").session(minji))
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].checked").value(hasItem(true)))
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].buyerName").value(hasItem("민지")));
        mvc.perform(delete("/api/trips/1/shopping/items/SPEAKER").session(minji))
                .andExpect(jsonPath("$.items[?(@.key == 'SPEAKER')].checked").value(hasItem(false)));
    }

    @Test
    void 살_것은_담았어요를_눌러도_누가_맡지_않는다() throws Exception {
        mvc.perform(put("/api/trips/1/shopping/checked/SOJU").session(TestLogin.as(mvc, "민지")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].checked").value(hasItem(true)))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].buyerName").value(hasItem((Object) null)));
        mvc.perform(delete("/api/trips/1/shopping/checked/SOJU").session(TestLogin.as(mvc, "도윤")))
                .andExpect(jsonPath("$.items[?(@.key == 'SOJU')].checked").value(hasItem(false)));
    }

    private ResultActions writeMemo(String who, String memo, String before) throws Exception {
        var body = "{ \"memo\": \"" + memo + "\", \"before\": \"" + before + "\" }";
        return mvc.perform(put("/api/trips/1/shopping/memo").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 메모는_누구나_적고_그사이_남이_고쳤으면_409() throws Exception {
        writeMemo("민지", "숯은 펜션에 있대", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.memo").value("숯은 펜션에 있대"));
        writeMemo("도윤", "새우 못 먹는 사람 있음", "").andExpect(status().isConflict());
        writeMemo("도윤", "숯은 펜션에 있대. 새우 빼기", "숯은 펜션에 있대").andExpect(status().isOk());
        writeMemo("민지", "가".repeat(1001), "").andExpect(status().isBadRequest());
    }

    private ResultActions addMemoLine(String who, String text) throws Exception {
        return mvc.perform(post("/api/trips/1/shopping/memo/lines").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content("{ \"text\": \"" + text + "\" }"));
    }

    private ResultActions checkMemoLine(String who, String text, boolean checked) throws Exception {
        return mvc.perform(put("/api/trips/1/shopping/memo/lines").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"text\": \"" + text + "\", \"checked\": " + checked + " }"));
    }

    @Test
    void 살_것_한_줄은_살_것_묶음_끝에_붙고_없으면_맨_끝에_붙는다() throws Exception {
        addMemoLine("민지", "과자").andExpect(status().isCreated()).andExpect(jsonPath("$.memo").value("- 과자"));

        writeMemo("민지", "살 것\\n- 삼겹살 2kg\\n\\n알아 둘 것\\n새우 빼기", "- 과자").andExpect(status().isOk());
        addMemoLine("도윤", "마시멜로  2봉 (도윤)").andExpect(jsonPath("$.memo")
                .value("살 것\n- 삼겹살 2kg\n- 마시멜로 2봉 (도윤)\n\n알아 둘 것\n새우 빼기"));
    }

    @Test
    void 메모_줄은_여럿이_눌러도_서로_안_덮고_지워진_줄이면_404() throws Exception {
        writeMemo("민지", "- 삼겹살 2kg\\n- 소주 5병", "").andExpect(status().isOk());
        checkMemoLine("민지", "삼겹살 2kg", true).andExpect(jsonPath("$.memo").value("✓ 삼겹살 2kg\n- 소주 5병"));
        checkMemoLine("도윤", "소주 5병", true).andExpect(jsonPath("$.memo").value("✓ 삼겹살 2kg\n✓ 소주 5병"));
        checkMemoLine("민지", "소주 5병", true).andExpect(status().isOk());
        checkMemoLine("민지", "소주 5병", false).andExpect(jsonPath("$.memo").value("✓ 삼겹살 2kg\n- 소주 5병"));
        checkMemoLine("민지", "없는 줄", true).andExpect(status().isNotFound());
    }

    @Test
    void 메모가_가득_차면_한_줄도_더_안_붙는다() throws Exception {
        writeMemo("민지", "가".repeat(995), "").andExpect(status().isOk());
        addMemoLine("민지", "마시멜로 2봉").andExpect(status().isConflict());
        addMemoLine("민지", " ").andExpect(status().isBadRequest());
    }
}
