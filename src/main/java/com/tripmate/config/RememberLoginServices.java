package com.tripmate.config;

import com.tripmate.service.GuestService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.CookieTheftException;
import org.springframework.security.web.authentication.rememberme.InvalidCookieException;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

// "로그인 기억하기". 쿠키 값은 쓸 때마다 바뀌고, 옛 값이 다시 오면 Spring Security 가 도둑맞은 것으로 보고 그 사람 토큰을 다 지운다.
// 그런데 배포로 세션이 사라진 뒤 열려 있던 방 화면은 요청 여러 개를 같은 쿠키로 한꺼번에 보낸다.
// 첫 요청이 값을 바꾸면 나머지가 도둑으로 몰려 손님은 자기 자리를 잃는다. 그래서 방금 바뀐 옛 값은 잠깐만 같은 사람으로 본다
class RememberLoginServices extends PersistentTokenBasedRememberMeServices {

    private static final Duration SAME_MOMENT = Duration.ofSeconds(20);

    private record OldToken(String value, Instant changedAt) {
        boolean isFresh() {
            return changedAt.plus(SAME_MOMENT).isAfter(Instant.now());
        }
    }

    private final PersistentTokenRepository tokens;
    // 쿠키 번호(series) → 방금 바뀐 옛 값. 서버가 한 대라 메모리에 둔다
    private final Map<String, OldToken> justChanged = new HashMap<>();

    RememberLoginServices(String key, UserDetailsService userDetailsService, PersistentTokenRepository tokens) {
        super(key, userDetailsService, tokens);
        this.tokens = tokens;
    }

    // 세션이 끝난 뒤 쿠키만 들고 누른 로그아웃도 누구인지 찾아 토큰을 지운다. 안 지우면 베껴 둔 쿠키로 다시 들어올 수 있다
    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        super.logout(request, response, authentication != null ? authentication : autoLogin(request, response));
    }

    // 카카오 로그인을 취소하거나 실패해도 쿠키를 지우지 않는다. 지우면 손님은 세션이 끝난 뒤 자기 자리를 잃는다
    @Override
    public void loginFail(HttpServletRequest request, HttpServletResponse response) {
    }

    // 두 요청이 같은 값을 동시에 바꾸지 않게 한 줄로 세운다. 세션이 없는 요청만 여기로 온다
    @Override
    protected synchronized UserDetails processAutoLoginCookie(String[] cookieTokens, HttpServletRequest request,
            HttpServletResponse response) {
        justChanged.values().removeIf(old -> !old.isFresh());
        var user = userOfJustChanged(cookieTokens, request, response);
        if (user == null) {
            user = checkAndChangeToken(cookieTokens, request, response);
            justChanged.put(cookieTokens[0], new OldToken(cookieTokens[1], Instant.now()));
        }

        // 쿠키로 다시 들어온 손님도 손님이었다고 새 세션에 남긴다. 안 남기면 카카오로 로그인할 때 자리가 안 옮겨진다
        var guest = user.getAuthorities().stream()
                .anyMatch(role -> SecurityConfig.GUEST_ROLE.equals(role.getAuthority()));
        if (guest) request.getSession().setAttribute(GuestService.GUEST_SESSION_KEY, user.getUsername());
        return user;
    }

    // 도둑맞은 쿠키면 그 사람 토큰이 다 지워진 뒤다. 그대로 던지면 화면이 500 이라, 잘못된 쿠키로 바꿔 로그인 안내로 보낸다
    private UserDetails checkAndChangeToken(String[] cookieTokens, HttpServletRequest request,
            HttpServletResponse response) {
        try {
            return super.processAutoLoginCookie(cookieTokens, request, response);
        } catch (CookieTheftException e) {
            logger.warn("이미 바뀐 기억 쿠키가 다시 와서 그 사람의 로그인 기억을 모두 지웠다");
            throw new InvalidCookieException(e.getMessage());
        }
    }

    // 방금 바뀐 옛 값이면 그 사람, 아니면 null(원래 검사로 간다).
    // 그사이 로그아웃·탈퇴로 표에서 지워졌으면 옛 값도 안 통한다
    private UserDetails userOfJustChanged(String[] cookieTokens, HttpServletRequest request,
            HttpServletResponse response) {
        if (cookieTokens.length != 2) return null;
        var old = justChanged.get(cookieTokens[0]);
        if (old == null || !old.value().equals(cookieTokens[1])) return null;
        var saved = tokens.getTokenForSeries(cookieTokens[0]);
        if (saved == null) return null;
        // 새 쿠키가 든 첫 답을 휴대폰이 못 받았을 수도 있다(두 번 누름, 끊긴 데이터). 지금 값을 다시 준다
        var current = new String[]{saved.getSeries(), saved.getTokenValue()};
        setCookie(current, getTokenValiditySeconds(), request, response);
        return getUserDetailsService().loadUserByUsername(saved.getUsername());
    }
}
