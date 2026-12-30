package com.tripmate.config;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 우리 화면이 아닌 곳에서 온 요청. 다른 시험은 TestAjaxHeader 가 머리글을 붙여 주므로 여기서는 그것 없이 만든다
@SpringBootTest
class ApiFromOurPagesTest {

    @Autowired
    WebApplicationContext context;

    MockMvc bare;

    @BeforeEach
    void setUp() {
        var security = context.getBean("springSecurityFilterChain", Filter.class);
        bare = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test
    void 머리글_없는_바꾸기_요청은_403() throws Exception {
        bare.perform(post("/api/invites/abc123def456")).andExpect(status().isForbidden());
        bare.perform(post("/api/logout")).andExpect(status().isForbidden());
    }

    @Test
    void 읽기와_화면_jQuery_요청은_그대로() throws Exception {
        bare.perform(get("/api/auth/options")).andExpect(status().isOk());
        bare.perform(post("/api/logout").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isNoContent());
    }

    @Test
    void 주소를_바꿔_써도_머리글이_없으면_403() throws Exception {
        bare.perform(post(URI.create("/%61pi/logout"))).andExpect(status().isForbidden());
    }

    @Test
    void 로그인_안_한_사람이_주소창으로_API_를_열어도_세션이_안_생긴다() throws Exception {
        // 스프링은 막힌 요청을 세션에 적어 두었다가 로그인 뒤 다시 연다. 우리는 안 쓰는데 켜 두면 부를 때마다 세션이 쌓인다
        var result = bare.perform(get("/api/me").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
    }
}
