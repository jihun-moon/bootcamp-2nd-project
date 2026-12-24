package com.tripmate.service;

import com.tripmate.entity.AppUser;
import com.tripmate.repository.AppUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// 이름만 쓰고 들어오는 손님. 손님도 AppUser 로 만들어 세션에 로그인시켜서 CurrentUser·TripAccess 가 그대로 돈다.
// 다음 날 같은 휴대폰은 "로그인 기억하기" 쿠키로 다시 들어온다. 나중에 카카오로 로그인하면 손님으로 한 것이 옮겨진다(GuestUpgraded)
@Service
public class GuestService {

    // 카카오 로그인이 끝났을 때 "이 브라우저는 손님이었다"를 알려고 세션에 손님 loginId 를 남긴다
    public static final String GUEST_SESSION_KEY = "tripmate.guest";
    // 링크만 있으면 누구나 손님이 될 수 있어 같은 곳(IP)에서 한 시간에 몇 번까지만 받는다. 방마다 손님 상한은 TripService.
    // 통신사 데이터는 여러 사람이 한 IP 를 나눠 써서(CGNAT) 같은 카페·같은 통신사 친구가 막히지 않게 넉넉히 둔다
    private static final int PER_IP_PER_HOUR = 40;
    // 서버 전체 받침. 프록시가 붙이는 X-Forwarded-For 를 꾸며 IP 를 바꿔 가며 손님을 끝없이 찍어 내도 여기서 멈춘다.
    // 친구 모임 수십 곳이 한꺼번에 몰려도 남을 만큼 넉넉하다
    private static final int ALL_PER_HOUR = 600;
    private static final String ALL = "*";
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int FORGET_AT = 1000;

    private final AppUserRepository appUserRepository;
    private final RememberMeServices rememberMeServices;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    // 알고 둔 한계: 횟수 셈이 서버 메모리라 서버 한 대 기준. 여러 대로 늘리면 Redis 같은 곳으로
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public GuestService(AppUserRepository appUserRepository, RememberMeServices rememberMeServices) {
        this.appUserRepository = appUserRepository;
        this.rememberMeServices = rememberMeServices;
    }

    // 방이 있는지 보기 전에 센다. 그래야 없는 초대 코드를 끝없이 넣어 보며 방을 찾는 것도 한도에 걸린다.
    // 서버 전체 한도(ALL)는 방이 있을 때만 센다(signIn). 여기서 세면 없는 코드 600번으로 모든 방의 손님 참여를 막을 수 있다
    public void countAttempt(HttpServletRequest request) {
        limit(request.getRemoteAddr(), PER_IP_PER_HOUR);
    }

    @Transactional
    public AppUser signIn(String name, HttpServletRequest request, HttpServletResponse response) {
        limit(ALL, ALL_PER_HOUR);
        var user = appUserRepository.save(AppUser.guest(name.strip()));
        var auth = UsernamePasswordAuthenticationToken.authenticated(user.getLoginId(), null,
                AuthorityUtils.createAuthorityList("ROLE_GUEST"));
        // 세션 고정 막기: 로그인 상태를 넣기 전에 세션 id 를 바꾼다
        request.getSession(true);
        request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        rememberMeServices.loginSuccess(request, response, auth);
        request.getSession().setAttribute(GUEST_SESSION_KEY, user.getLoginId());
        return user;
    }

    private void limit(String key, int perHour) {
        var now = Instant.now();
        forgetOld(now);
        var times = recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(WINDOW))) times.pollFirst();
            if (times.size() >= perHour) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 해 주세요");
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
