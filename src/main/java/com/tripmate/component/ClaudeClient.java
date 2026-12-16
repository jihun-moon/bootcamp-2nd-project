package com.tripmate.component;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Claude 메시지 API(https://api.anthropic.com/v1/messages)를 부른다.
// 스택 표에 없는 SDK 를 들이지 않고 카카오·오피넷처럼 RestTemplate 으로 JSON 을 주고받는다.
// 키가 없으면 enabled() 가 false 라 부르는 쪽이 규칙으로만 답하고 화면은 그대로 돈다
@Component
public class ClaudeClient {

    private static final String UNSET = "unset";
    private static final String URL = "https://api.anthropic.com/v1/messages";
    private static final String API_VERSION = "2026-10-21";
    // 안전 분류기가 거절하면 서버가 다른 모델로 같은 요청을 한 번 더 돌린다
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";
    // 한 사람이 한 시간에 부를 수 있는 수. 돈이 드는 호출이라 넘치면 429
    private static final int PER_HOUR = 30;
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int FORGET_AT = 1000;

    private final RestTemplate restTemplate;
    private final JsonMapper jsonMapper;
    private final String key;
    private final String model;
    private final Map<Long, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public ClaudeClient(@Qualifier("aiRestTemplate") RestTemplate restTemplate, JsonMapper jsonMapper,
                        @Value("${tripmate.ai.key}") String key, @Value("${tripmate.ai.model}") String model) {
        this.restTemplate = restTemplate;
        this.jsonMapper = jsonMapper;
        this.key = key;
        this.model = model;
    }

    public boolean enabled() {
        return !UNSET.equals(key) && !key.isBlank();
    }

    // 요청마다 다른 것은 답 길이 상한과 시스템 글뿐이라 둘을 받아 머리를 채운다
    public ObjectNode newRequest(int maxTokens, String system) {
        var body = jsonMapper.createObjectNode();
        body.put("max_tokens", maxTokens);
        body.put("system", system);
        return body;
    }

    // memberId 는 한 시간 한도를 세는 데만 쓴다. 실패하면 RestClientException 이 그대로 올라간다
    public JsonNode send(Long memberId, ObjectNode body) {
        limit(memberId);
        body.put("model", model);
        body.put("fallbacks", "default");
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", key);
        headers.set("anthropic-version", API_VERSION);
        headers.set("anthropic-beta", FALLBACK_BETA);
        var text = restTemplate.postForObject(URL, new HttpEntity<>(jsonMapper.writeValueAsString(body), headers),
                String.class);
        return jsonMapper.readTree(text);
    }

    // 응답의 text 블록만 이어 붙인다. thinking·tool_use 블록은 건너뛴다
    public static String textOf(JsonNode reply) {
        var out = new StringBuilder();
        for (var block : reply.path("content")) {
            if ("text".equals(block.path("type").asString())) out.append(block.path("text").asString());
        }
        return out.toString().strip();
    }

    private void limit(Long memberId) {
        var now = Instant.now();
        forgetOld(now);
        var times = recent.computeIfAbsent(memberId, id -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(WINDOW))) times.pollFirst();
            if (times.size() >= PER_HOUR) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "한 시간에 " + PER_HOUR + "번까지 물을 수 있어요");
            }
            times.addLast(now);
        }
    }

    // 한 번 부르고 다시 안 오는 사람 줄이 서버 메모리에 끝없이 쌓이지 않게, 줄이 많아지면 한 시간 넘게 조용한 줄을 지운다
    private void forgetOld(Instant now) {
        if (recent.size() < FORGET_AT) return;
        recent.values().removeIf(times -> {
            synchronized (times) {
                return times.isEmpty() || times.peekLast().isBefore(now.minus(WINDOW));
            }
        });
    }
}
