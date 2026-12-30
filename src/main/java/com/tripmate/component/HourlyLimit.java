package com.tripmate.component;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// 지난 한 시간에 몇 번 불렀는지 이름("user:3", "trip:1", IP)마다 세고 넘으면 429.
// 돈이 들거나(AI) 로그인 없이 되거나(손님) 바깥 사이트를 대신 여는(숙소 링크) 일에 쓴다. 쓰는 곳마다 하나씩 만든다.
// 알고 둔 한계: 서버 메모리에만 있어 다시 켜면 0 부터고 서버 한 대 기준이다. 여러 대로 늘리면 Redis 같은 곳으로
public class HourlyLimit {

    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int FORGET_AT = 1000;

    private final Map<String, Deque<Instant>> timesByName = new ConcurrentHashMap<>();

    public void count(String name, int perHour, String message) {
        var now = Instant.now();
        forgetOld(now);
        var times = timesByName.computeIfAbsent(name, key -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(WINDOW))) times.pollFirst();
            if (times.size() >= perHour) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, message);
            times.addLast(now);
        }
    }

    // 지난 한 시간에 센 수
    public int used(String name) {
        var times = timesByName.get(name);
        if (times == null) return 0;
        var since = Instant.now().minus(WINDOW);
        synchronized (times) {
            return (int) times.stream().filter(time -> time.isAfter(since)).count();
        }
    }

    // 한 번 부르고 다시 안 오는 사람 줄이 서버 메모리에 끝없이 쌓이지 않게, 줄이 많아지면 한 시간 넘게 조용한 줄을 지운다
    private void forgetOld(Instant now) {
        if (timesByName.size() < FORGET_AT) return;
        timesByName.values().removeIf(times -> {
            synchronized (times) {
                return times.isEmpty() || times.peekLast().isBefore(now.minus(WINDOW));
            }
        });
    }
}
