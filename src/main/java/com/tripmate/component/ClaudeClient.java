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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

// Claude 메시지 API(https://api.anthropic.com/v1/messages)를 부른다.
// 스택 표에 없는 SDK 를 들이지 않고 카카오·오피넷처럼 RestTemplate 으로 JSON 을 주고받는다.
// 키가 없으면 enabled() 가 false 라 부르는 쪽이 규칙으로만 답하고 화면은 그대로 돈다.
// 돈이 드는 호출이라 셋으로 막는다: 한 사람과 한 방이 한 시간에 부르는 수, 하루에 쓰는 토큰(서버 전체와 그 안의 한 사람 몫),
// 한꺼번에 답을 기다리는 수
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
    // 하루 토큰을 한 사람이 다 쓰면 다른 방까지 AI 가 멈춘다. 한 사람은 4분의 1, 손님은 모두 합쳐 절반까지
    private static final int PERSON_SHARE = 4;
    private static final int GUEST_SHARE = 2;
    // 답을 기다리는 요청은 서버의 일꾼(스레드)을 하나씩 붙잡는다. 이보다 많으면 다른 화면까지 느려져 조금 뒤에 묻게 한다
    public static final int MAX_WAITING = 30;
    private static final int SEAT_WAIT_SECONDS = 2;
    private static final String TOO_BUSY = "지금 묻는 사람이 많아요. 조금 뒤에 다시 해 주세요";
    private static final String ROOM_FULL =
            "이 방은 한 시간에 " + ROOM_PER_HOUR + "번까지 물을 수 있어요. 조금 뒤에 다시 물어봐 주세요";
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final RestTemplate restTemplate;
    private final JsonMapper jsonMapper;
    private final String key;
    private final String model;
    private final long dailyTokens;
    private final HourlyLimit hourly = new HourlyLimit();
    private final Semaphore waiting = new Semaphore(MAX_WAITING);
    // 오늘(한국 날짜) 쓴 토큰. 서버 전체, 손님 모두, 계정마다. 날짜가 바뀌면 0 부터
    private LocalDate usedOn = LocalDate.now(KOREA);
    private long usedTokens;
    private long usedByGuests;
    private final Map<Long, Long> usedByPerson = new HashMap<>();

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
        checkDailyTokens(me);
        // 어차피 못 보낼 질문이면 그 사람의 횟수를 쓰기 전에 돌려보낸다
        if (hourly.used(tripKey(me)) >= ROOM_PER_HOUR) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, ROOM_FULL);
        }
        if (waiting.availablePermits() == 0) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, TOO_BUSY);
        }
        var perHour = perHour();
        hourly.count(userKey(me), perHour, "한 시간에 " + perHour + "번까지 물을 수 있어요. 조금 뒤에 다시 물어봐 주세요");
        hourly.count(tripKey(me), ROOM_PER_HOUR, ROOM_FULL);
        return sendMore(me, body);
    }

    public int perHour() {
        return isGuest() ? GUEST_PER_HOUR : PER_HOUR;
    }

    // 손님인지는 로그인 정보(ROLE_GUEST)로 본다. me.getUser() 는 지연 로딩이라 트랜잭션 밖에서 열면 깨진다
    private static boolean isGuest() {
        var login = SecurityContextHolder.getContext().getAuthentication();
        return login != null && login.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_GUEST".equals(authority.getAuthority()));
    }

    // 같은 질문 안에서 이어 보내는 것(방 비서가 도구 결과를 붙여 다시 묻는 차례). 한 시간 한도는 안 세고 하루 토큰만 본다
    public JsonNode sendMore(Member me, ObjectNode body) {
        checkDailyTokens(me);
        if (!takeSeat()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, TOO_BUSY);
        try {
            var reply = post(body);
            addUsage(me, reply.path("usage"));
            return reply;
        } finally {
            waiting.release();
        }
    }

    // 답하던 중에 자리가 없다고 그만두면 앞에서 쓴 토큰이 버려진다. 서른 자리는 금방금방 나서 잠깐 기다려 본다
    private boolean takeSeat() {
        try {
            return waiting.tryAcquire(SEAT_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private JsonNode post(ObjectNode body) {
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

    // 이번 한 시간에 더 할 수 있는 질문 수(화면에 보인다). 내 한도와 방 한도 중 적은 쪽
    public int left(Member me) {
        return Math.min(perHour() - hourly.used(userKey(me)), ROOM_PER_HOUR - hourly.used(tripKey(me)));
    }

    private static String userKey(Member me) {
        return "user:" + me.getUser().getId();
    }

    private static String tripKey(Member me) {
        return "trip:" + me.getTrip().getId();
    }

    // 오늘 몫을 다 써서 내일까지 못 묻나. 화면이 "조금 뒤에"와 "내일"을 가려 말한다
    public synchronized boolean isDoneToday(Member me) {
        resetIfNewDay();
        var mine = usedByPerson.getOrDefault(me.getUser().getId(), 0L);
        var guestsDone = isGuest() && usedByGuests >= dailyTokens / GUEST_SHARE;
        return usedTokens >= dailyTokens || mine >= dailyTokens / PERSON_SHARE || guestsDone;
    }

    private void checkDailyTokens(Member me) {
        if (isDoneToday(me)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "오늘 AI를 쓸 수 있는 양을 다 썼어요. 내일 다시 열려요");
        }
    }

    // 캐시에서 읽은 입력은 값이 1/20 이라 빼고, 새로 읽은 입력·캐시에 쓴 입력·답을 센다
    private synchronized void addUsage(Member me, JsonNode usage) {
        resetIfNewDay();
        var before = usedTokens;
        var used = usage.path("input_tokens").asLong() + usage.path("cache_creation_input_tokens").asLong()
                + usage.path("output_tokens").asLong();
        usedTokens += used;
        if (isGuest()) usedByGuests += used;
        var mine = usedByPerson.merge(me.getUser().getId(), used, Long::sum);
        if (mine >= dailyTokens / PERSON_SHARE) {
            log.warn("계정 {} 이 하루에 쓸 수 있는 AI 토큰을 다 썼다", me.getUser().getId());
        }
        if (before < dailyTokens && usedTokens >= dailyTokens) {
            log.warn("AI 하루 토큰 한도 {} 를 다 써서 내일까지 AI 를 쉰다", dailyTokens);
        }
    }

    private void resetIfNewDay() {
        var today = LocalDate.now(KOREA);
        if (today.equals(usedOn)) return;
        usedOn = today;
        usedTokens = 0;
        usedByGuests = 0;
        usedByPerson.clear();
    }

    // 응답의 text 블록만 이어 붙인다. thinking·tool_use 블록은 건너뛴다
    public static String textOf(JsonNode reply) {
        var out = new StringBuilder();
        for (var block : reply.path("content")) {
            if ("text".equals(block.path("type").asString())) out.append(block.path("text").asString());
        }
        return out.toString().strip();
    }
}
