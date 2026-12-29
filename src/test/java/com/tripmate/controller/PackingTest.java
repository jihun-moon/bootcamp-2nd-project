package com.tripmate.controller;

import com.tripmate.TestApi;
import com.tripmate.TestLogin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

// 내 짐. 예시 방(id 1)의 민지와 도윤
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PackingTest {

    private static final String URL = "/api/trips/1/packing";

    @Autowired
    MockMvc mvc;

    private TestApi api;
    private MockHttpSession minji;
    private MockHttpSession doyun;

    @BeforeEach
    void login() throws Exception {
        api = new TestApi(mvc);
        minji = TestLogin.as(mvc, "민지");
        doyun = TestLogin.as(mvc, "도윤");
    }

    private static List<String> labels(JsonNode items) {
        var labels = new ArrayList<String>();
        items.forEach(item -> labels.add(item.get("label").asString()));
        return labels;
    }

    @Test
    void 처음_열면_기본_목록이_있고_챙긴_표시는_나만_본다() throws Exception {
        var mine = api.call(get(URL).session(minji), null, 200);
        assertThat(labels(mine)).contains("휴대폰 충전기", "갈아입을 옷");

        var firstId = mine.get(0).get("id").asLong();
        api.call(put(URL + "/" + firstId).session(minji), "{ \"packed\": true }", 204);
        assertThat(api.call(get(URL).session(minji), null, 200).get(0).get("packed").asBoolean()).isTrue();
        assertThat(api.call(get(URL).session(doyun), null, 200).get(0).get("packed").asBoolean()).isFalse();
    }

    @Test
    void 남의_짐은_못_고치고_못_지운다() throws Exception {
        var mine = api.call(get(URL).session(minji), null, 200);
        var itemUrl = URL + "/" + mine.get(0).get("id").asLong();
        api.call(put(itemUrl).session(doyun), "{ \"packed\": true }", 404);
        api.call(delete(itemUrl).session(doyun), null, 404);
    }

    @Test
    void 더하고_지우고_같은_이름은_한_번만() throws Exception {
        var items = api.call(post(URL).session(minji), "{ \"label\": \"안대\" }", 201);
        assertThat(labels(items)).contains("안대", "신분증");
        api.call(post(URL).session(minji), "{ \"label\": \" 안대 \" }", 409);
        api.call(post(URL).session(minji), "{ \"label\": \"\" }", 400);

        var lastId = items.get(items.size() - 1).get("id").asLong();
        api.call(delete(URL + "/" + lastId).session(minji), null, 204);
        assertThat(labels(api.call(get(URL).session(minji), null, 200))).doesNotContain("안대");
    }

    @Test
    void 방을_나가면_내_짐도_지워진다() throws Exception {
        api.call(get(URL).session(minji), null, 200);
        api.call(delete("/api/trips/1/members/2").session(minji), null, 204);
        api.call(get(URL).session(minji), null, 404);
    }
}
