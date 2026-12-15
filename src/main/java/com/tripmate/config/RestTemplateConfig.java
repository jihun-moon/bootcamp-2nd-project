package com.tripmate.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

// 카카오·오피넷을 부를 때 쓴다(기본). 바깥 서버가 느리면 역할 보드가 같이 멈추니 시간 제한을 둔다. AI 는 aiRestTemplate
@Configuration
public class RestTemplateConfig {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    // AI 는 답을 쓰는 데 몇 초에서 수십 초가 걸린다. 화면이 기다리는 동안만 쓰니 따로 길게 둔다
    private static final Duration AI_TIMEOUT = Duration.ofSeconds(60);

    @Bean
    @Primary
    public RestTemplate restTemplate() {
        return withTimeout(TIMEOUT);
    }

    @Bean
    public RestTemplate aiRestTemplate() {
        return withTimeout(AI_TIMEOUT);
    }

    private static RestTemplate withTimeout(Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(readTimeout);
        return new RestTemplate(factory);
    }
}
