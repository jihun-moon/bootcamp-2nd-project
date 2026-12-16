package com.tripmate.component;

import com.tripmate.entity.Member;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Claude 메시지 API(https://api.anthropic.com/v1/messages)를 부른다.
// 스택 표에 없는 SDK 를 들이지 않고 카카오·오피넷처럼 RestTemplate 으로 JSON 을 주고받는다.
// 키가 없으면 enabled() 가 false 라 부르는 쪽이 규칙으로만 답하고 화면은 그대로 돈다.
// 돈이 드는 호출이라 셋으로 막는다: 한 사람이 한 시간에 부르는 수, 한 방이 한 시간에 부르는 수, 서버 전체가 하루에 쓰는 토큰
@Component
public class ClaudeClient {

    private static final Logger log = LoggerFactory.getLogger(ClaudeClient.class);
    private static final String UNSET = "unset";
    private static final String URL = "https://api.anthropic.com/v1/messages";
    private static final String API_VERSION = "2026-10-21";
    // 안전 분류기가 거절하면 서버가 다른 모델로 같은 요청을 한 번 더 돌린다
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";
    // 한 사람이 한 시간에 할 수 있는 질문 수. 넘치면 429. 방 비서가 한 질문 안에서 도구를 부르며 더 보내는 것은 안 센다
    public static final int PER_HOUR = 20;
    // 손님은 초대 코드만 있으면 계정이 계속 생기므로 적게 준다
    public static final int GUEST_PER_HOUR = 5;
    // 한 방 전체가 한 시간에 할 수 있는 질문 수. 손님 계정을 여럿 만들어 하루 토큰을 태우는 것을 방 단위에서 끊는다
    public static final int ROOM_PER_HOUR = 60;
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int FORGET_AT = 1000;

    private final RestTemplate restTemplate;
    private final JsonMapper jsonMapper;
    private final String key;
    private final String model;
    private final long dailyTokens;
    // "user:3", "trip:1" 처럼 사람과 방을 같은 줄에 따로 센다
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();
    // 오늘(한국 날짜) 쓴 토큰. 날짜가 바뀌면 0 부터
    private LocalDate usedOn = LocalDate.now(KOREA);
    private long usedTokens;

    public ClaudeClient(@Qualifier("aiRestTemplate") RestTemplate restTemplate, JsonMapper jsonMapper,
                        @Value("${tripmate.ai.key}") String key, @Value("${tripmate.ai.model}") String model,
                        @Value("${tripmate.ai.daily-tokens}") long dailyTokens) {
        this.restTemplate = restTemplate;
        this.jsonMapper = jsonMapper;
        this.key = key;
        this.model = model;
        this.dailyTokens = dailyTokens;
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

    // 새 질문 하나. 사람은 방 자리가 아니라 계정으로 센다(방 20개에 앉은 한 사람이 20배를 쓰지 못하게),
    // 방은 그 방 전체로 센다(손님을 여럿 만들어도 방 한도를 넘지 못하게). 실패하면 RestClientException 이 그대로 올라간다
    public JsonNode send(Member me, ObjectNode body) {
        checkDailyTokens();
        var perHour = perHour();
        limit(userKey(me), perHour, "한 시간에 " + perHour + "번까지 물을 수 있어요. 조금 뒤에 다시 물어봐 주세요");
        limit(tripKey(me), ROOM_PER_HOUR, "이 방은 한 시간에 " + ROOM_PER_HOUR + "번까지 물을 수 있어요. 조금 뒤에 다시 물어봐 주세요");
        return sendMore(body);
    }

    // 손님인지는 로그인 정보(ROLE_GUEST)로 본다. me.getUser() 는 지연 로딩이라 트랜잭션 밖에서 열면 깨진다
    public int perHour() {
        var login = SecurityContextHolder.getContext().getAuthentication();
        var guest = login != null && login.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_GUEST".equals(authority.getAuthority()));
        return guest ? GUEST_PER_HOUR : PER_HOUR;
    }

    // 같은 질문 안에서 이어 보내는 것(방 비서가 도구 결과를 붙여 다시 묻는 차례). 사람 한도는 안 세고 하루 토큰만 본다
    public JsonNode sendMore(ObjectNode body) {
        checkDailyTokens();
        body.put("model", model);
        body.put("fallbacks", "default");
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", key);
        headers.set("anthropic-version", API_VERSION);
        headers.set("anthropic-beta", FALLBACK_BETA);
        var text = restTemplate.postForObject(URL, new HttpEntity<>(jsonMapper.writeValueAsString(body), headers),
                String.class);
        var reply = jsonMapper.readTree(text);
        addUsage(reply.path("usage"));
        return reply;
    }

    // 이번 한 시간에 더 할 수 있는 질문 수(화면에 보인다). 내 한도와 방 한도 중 적은 쪽
    public int left(Member me) {
        return Math.min(perHour() - usedInWindow(userKey(me)), ROOM_PER_HOUR - usedInWindow(tripKey(me)));
    }

    private int usedInWindow(String key) {
        var times = recent.get(key);
        if (times == null) return 0;
        var since = Instant.now().minus(WINDOW);
        synchronized (times) {
            return (int) times.stream().filter(time -> time.isAfter(since)).count();
        }
    }

    private static String userKey(Member me) {
        return "user:" + me.getUser().getId();
    }

    private static String tripKey(Member me) {
        return "trip:" + me.getTrip().getId();
    }

    private synchronized void checkDailyTokens() {
        resetIfNewDay();
        if (usedTokens >= dailyTokens) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "오늘 AI를 쓸 수 있는 양을 다 썼어요. 내일 다시 열려요");
        }
    }

    // 캐시에서 읽은 입력은 값이 1/10 이라 빼고, 새로 읽은 입력·캐시에 쓴 입력·답을 센다
    private synchronized void addUsage(JsonNode usage) {
        resetIfNewDay();
        var before = usedTokens;
        usedTokens += usage.path("input_tokens").asLong() + usage.path("cache_creation_input_tokens").asLong()
                + usage.path("output_tokens").asLong();
        if (before < dailyTokens && usedTokens >= dailyTokens) {
            log.warn("AI 하루 토큰 한도 {} 를 다 써서 내일까지 AI 를 쉰다", dailyTokens);
        }
    }

    private void resetIfNewDay() {
        var today = LocalDate.now(KOREA);
        if (today.equals(usedOn)) return;
        usedOn = today;
        usedTokens = 0;
    }

    // 응답의 text 블록만 이어 붙인다. thinking·tool_use 블록은 건너뛴다
    public static String textOf(JsonNode reply) {
        var out = new StringBuilder();
        for (var block : reply.path("content")) {
            if ("text".equals(block.path("type").asString())) out.append(block.path("text").asString());
        }
        return out.toString().strip();
    }

    private void limit(String key, int perHour, String message) {
        var now = Instant.now();
        forgetOld(now);
        var times = recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(WINDOW))) times.pollFirst();
            if (times.size() >= perHour) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, message);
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
