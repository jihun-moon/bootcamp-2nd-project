package com.tripmate.service;

import com.tripmate.component.HourlyLimit;
import com.tripmate.entity.AppUser;
import com.tripmate.repository.AppUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 이름만 쓰고 들어오는 손님. 손님도 AppUser 로 만들어 세션에 로그인시켜서 CurrentUser·TripAccess 가 그대로 돈다.
// 다음 날 같은 휴대폰은 "로그인 기억하기" 쿠키로 다시 들어온다. 나중에 카카오로 로그인하면 손님으로 한 것이 옮겨진다(GuestUpgraded)
@Service
public class GuestService {

    // 카카오 로그인이 끝났을 때 "이 브라우저는 손님이었다"를 알려고 세션에 손님 loginId 를 남긴다
    public static final String GUEST_SESSION_KEY = "tripmate.guest";
    // 링크만 있으면 누구나 손님이 될 수 있어 같은 곳(IP)에서 한 시간에 몇 번까지만 받는다. 방마다 손님 상한은 TripService.
    // 통신사 데이터는 여러 사람이 한 IP 를 나눠 써서(CGNAT) 같은 카페·같은 통신사 친구가 막히지 않게 넉넉히 둔다
    private static final int PER_IP_PER_HOUR = 40;
    // 방장 한 사람의 방들에 한 시간에 들어올 수 있는 손님. 30명 방 다섯을 채울 만큼이다.
    // 이게 없으면 한 사람이 방을 여러 개 만들어 IP 를 바꿔 가며 채우는 것만으로 서버 전체 몫이 바닥나 남의 방도 막힌다
    private static final int PER_HOST_PER_HOUR = 150;
    // 서버 전체 받침. 계정까지 여럿 만들어 손님을 찍어 내도 여기서 멈춘다. 모임 백 곳이 한꺼번에 몰려도 남는다
    private static final int ALL_PER_HOUR = 3_000;
    private static final String ALL = "*";
    private static final String TOO_MANY = "잠시 뒤 다시 해 주세요";

    private final AppUserRepository appUserRepository;
    private final RememberMeServices rememberMeServices;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    private final HourlyLimit hourly = new HourlyLimit();

    public GuestService(AppUserRepository appUserRepository, RememberMeServices rememberMeServices) {
        this.appUserRepository = appUserRepository;
        this.rememberMeServices = rememberMeServices;
    }

    // 방이 있는지 보기 전에 센다. 그래야 없는 초대 코드를 끝없이 넣어 보며 방을 찾는 것도 한도에 걸린다.
    // 방장·서버 전체 한도는 방이 있을 때만 센다(signIn). 여기서 세면 없는 코드만 넣어도 모든 방의 손님 참여를 막을 수 있다
    public void countAttempt(HttpServletRequest request) {
        // Railway 앞단이 손님의 진짜 주소를 X-Real-IP 에 넣는다. 손님이 꾸며 보낸 값은 앞단이 덮어쓴다. 로컬에는 이 머리글이 없다
        var realIp = request.getHeader("X-Real-IP");
        hourly.count(realIp == null ? request.getRemoteAddr() : realIp, PER_IP_PER_HOUR, TOO_MANY);
    }

    @Transactional
    public AppUser signIn(String name, Long hostUserId, HttpServletRequest request, HttpServletResponse response) {
        hourly.count("host:" + hostUserId, PER_HOST_PER_HOUR, TOO_MANY);
        hourly.count(ALL, ALL_PER_HOUR, TOO_MANY);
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
}
