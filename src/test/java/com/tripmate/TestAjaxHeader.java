package com.tripmate;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// 시험의 모든 요청에 화면 jQuery 처럼 X-Requested-With 를 붙인다. 서버는 이 머리글 없는 /api 바꾸기 요청을 거른다(SecurityConfig)
@Configuration
public class TestAjaxHeader {

    @Bean
    MockMvcBuilderCustomizer ajaxHeader() {
        return builder -> builder.defaultRequest(get("/").header("X-Requested-With", "XMLHttpRequest"));
    }
}
