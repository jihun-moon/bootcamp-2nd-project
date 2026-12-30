package com.tripmate.config;

import com.tripmate.component.HourlyLimit;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.service.GuestService;
import com.tripmate.service.GuestUpgraded;
import com.tripmate.service.KakaoUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.web.server.servlet.CookieSameSiteSupplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.log.LogFormatUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;

@Configuration
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private static final String REMEMBER_COOKIE = "tm_remember";
    static final String GUEST_ROLE = "ROLE_GUEST";
    private static final Duration REMEMBER_FOR = Duration.ofDays(60);
    // 우리 화면의 jQuery 가 같은 사이트 요청에 늘 붙이는 머리글. 다른 사이트의 form 은 못 붙이고, 다른 사이트 스크립트가 붙이면 CORS 사전 요청에서 막힌다
    private static final String AJAX_HEADER = "X-Requested-With";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    // 카카오 로그인 단추는 누를 때마다 세션을 만든다. 한 주소에서 계속 부르면 메모리가 차서 한 시간에 이만큼만 받는다.
    // 통신사 데이터는 여러 사람이 한 주소를 나눠 써서 넉넉히 둔다
    private static final int KAKAO_LOGIN_PER_HOUR = 300;

    // 스크립트는 우리 서버와 jQuery CDN 만. 화면에 끼어든 <script> 는 돌지 않는다(XSS 를 한 겹 더 막음).
    // 글꼴·스타일은 cdnjs(Pretendard), 숙소 사진은 예약 사이트 https 주소라 img 는 https 전체.
    // style 'unsafe-inline' 은 jQuery .css() 와 막대 너비 같은 style 속성 때문. 스크립트에는 주지 않는다
    private static final String CSP = "default-src 'self'; "
            // 호스트 전체를 열면 같은 곳의 옛 AngularJS 로 CSP 를 우회할 수 있어 쓰는 jQuery 파일 하나만 연다
            + "script-src 'self' https://ajax.googleapis.com/ajax/libs/jquery/3.7.1/jquery.min.js "
            // 카카오 지도: 부르는 파일 하나와 그 파일이 받아 오는 폴더만
            + "https://dapi.kakao.com/v2/maps/sdk.js https://t1.kakaocdn.net/mapjsapi/ "
            // 카톡 공유(초대 보내기): 판을 고정한 파일 하나. 휴대폰은 kapi 에 물어 카톡 앱을, PC 는 sharer 창을 연다
            + "https://t1.kakaocdn.net/kakao_js_sdk/2.8.5/kakao.min.js; "
            + "style-src 'self' 'unsafe-inline' https://cdnjs.cloudflare.com; font-src https://cdnjs.cloudflare.com; "
            + "img-src 'self' data: https:; connect-src 'self' https://kapi.kakao.com/v2/api/kakaolink/; "
            + "frame-ancestors 'none'; base-uri 'self'; "
            + "form-action 'self' https://sharer.kakao.com/picker/link";

    // "로그인 기억하기": 손님은 다음 날 같은 휴대폰으로 다시 오면 나로 들어와야 하고, 카카오도 세션이 끝나도 이어진다.
    // 토큰은 persistent_logins 표에(해시가 아니라 무작위 값을 쿠키·표에 두고 쓸 때마다 바꾼다, 옛 값이 다시 오면 도둑맞은 것으로 보고 지움)
    @Bean
    PersistentTokenRepository persistentTokenRepository(DataSource dataSource) {
        var repository = new JdbcTokenRepositoryImpl();
        repository.setDataSource(dataSource);
        return repository;
    }

    // 기억 쿠키로 다시 들어올 때 loginId 로 사람을 찾는다. 손님은 ROLE_GUEST
    @Bean
    UserDetailsService userDetailsService(AppUserRepository appUserRepository) {
        return loginId -> appUserRepository.findByLoginId(loginId)
                .map(user -> User.withUsername(loginId).password("")
                        .authorities(user.isGuest() ? GUEST_ROLE : "ROLE_USER").build())
                .orElseThrow(() -> new UsernameNotFoundException(loginId));
    }

    @Bean
    RememberMeServices rememberMeServices(UserDetailsService userDetailsService, PersistentTokenRepository tokens,
            @Value("${tripmate.remember-key:}") String key,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secure) {
        // 키가 없으면 켤 때마다 새로 만든다. 기억 토큰은 표에서 확인하므로 키가 바뀌어도 이미 받은 쿠키는 그대로 쓴다
        var rememberKey = key.isBlank() ? UUID.randomUUID().toString() : key;
        var services = new RememberLoginServices(rememberKey, userDetailsService, tokens);
        services.setAlwaysRemember(true);
        services.setTokenValiditySeconds((int) REMEMBER_FOR.toSeconds());
        services.setCookieName(REMEMBER_COOKIE);
        services.setUseSecureCookie(secure);
        return services;
    }

    // 기억 쿠키에도 SameSite=Lax 를 붙인다. application.yaml 의 same-site 는 세션 쿠키에만 붙어서,
    // 이것이 없으면 Firefox·Safari 는 다른 사이트의 POST 에 기억 쿠키를 실어 보내 로그인된 채로 요청이 들어온다
    @Bean
    CookieSameSiteSupplier rememberCookieSameSite() {
        return CookieSameSiteSupplier.ofLax().whenHasName(REMEMBER_COOKIE);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, KakaoUserService kakaoUserService,
            RememberMeServices rememberMeServices, PersistentTokenRepository tokens,
            OAuth2AuthorizedClientService authorizedClients, ApplicationEventPublisher events) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        http
                // 쿠키가 SameSite=Lax 이고, /api 를 바꾸는 요청은 X-Requested-With 머리글이 있어야 받는다(apiFromOurPages).
                // 다른 사이트의 form 은 이 머리글을 못 붙이고 스크립트는 CORS 사전 요청에서 막힌다. 그래서 CSRF 토큰을 따로 두지 않는다
                .csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(apiFromOurPages(paths.matcher("/api/**")), LogoutFilter.class)
                .addFilterBefore(beforeKakaoLogin(paths.matcher("/oauth2/authorization/**"), rememberMeServices),
                        LogoutFilter.class)
                // 화면(Thymeleaf)은 누구나 열 수 있고, 데이터는 화면의 jQuery 가 /api 로 읽는다. 로그인 검사는 /api 에서 한다
                .authorizeHttpRequests(auth -> auth
                        // 실시간 알림(SSE)이 끝날 때 서버가 같은 요청을 안에서 한 번 더 돌린다. 들어올 때 이미 검사했고
                        // 그사이 로그아웃·탈퇴했으면 여기서 막혀 AuthorizationDeniedException 만 로그에 쌓인다
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/api/auth/options").permitAll()
                        // 손님 참여는 로그인 전에 부른다. JSON 만 받아(@RequestBody) 다른 사이트의 form POST 는 415 라 로그인 CSRF 가 안 된다
                        .requestMatchers(HttpMethod.POST, "/api/invites/*/guest").permitAll()
                        // 방문 수는 로그인 전 소개 페이지에서 센다. 숫자 하나만 더하고 돌려주는 것은 없다
                        .requestMatchers(HttpMethod.POST, "/api/visits").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                // 막힌 요청을 세션에 적어 두었다가 로그인 뒤 다시 여는 기능은 안 쓴다(로그인하면 늘 /login/done 으로 간다).
                // 켜 두면 로그인 안 한 사람이 /api 를 부를 때마다 세션이 하나씩 생겨 메모리가 찬다
                .requestCache(cache -> cache.disable())
                // API 는 로그인 화면으로 넘기지 않고 401 만 준다. 화면의 common.js 가 받아서 /login 으로 보낸다
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), paths.matcher("/api/**")))
                // loginPage 를 주지 않으면 Spring Security 가 기본 로그인 화면을 /login 에 띄운다. 우리 화면(LoginPageController)을 쓴다
                .oauth2Login(oauth -> oauth
                        .loginPage("/login")
                        .userInfoEndpoint(u -> u.userService(kakaoUserService))
                        .successHandler(kakaoSuccess(tokens, authorizedClients, events))
                        .failureHandler(kakaoFailure()))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                        .referrerPolicy(r -> r.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .rememberMe(r -> r.rememberMeServices(rememberMeServices))
                .logout(logout -> logout
                        .logoutRequestMatcher(paths.matcher(HttpMethod.POST, "/api/logout"))
                        .logoutSuccessHandler((req, res, a) -> res.setStatus(HttpStatus.NO_CONTENT.value())));
        return http.build();
    }

    // 몸통 없는 POST(초대 링크 새로 만들기, 초대 코드로 들어가기 같은 것)는 JSON 검사(415)에 안 걸리므로 머리글로 한 번 더 막는다
    private static OncePerRequestFilter apiFromOurPages(RequestMatcher api) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws IOException, ServletException {
                // 주소 글자로 견주면 /%61pi/ 처럼 바꿔 쓴 것이 빠져나간다
                var changesData = api.matches(req) && !SAFE_METHODS.contains(req.getMethod());
                if (changesData && req.getHeader(AJAX_HEADER) == null) {
                    res.sendError(HttpStatus.FORBIDDEN.value());
                    return;
                }
                chain.doFilter(req, res);
            }
        };
    }

    // 한도를 넘으면 세션을 만들기 전에 로그인 화면으로 돌려보낸다
    private static OncePerRequestFilter beforeKakaoLogin(RequestMatcher kakaoLogin, RememberMeServices rememberMe) {
        var hourly = new HourlyLimit();
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws IOException, ServletException {
                try {
                    if (kakaoLogin.matches(req)) {
                        hourly.count(HourlyLimit.addressOf(req), KAKAO_LOGIN_PER_HOUR, "로그인을 너무 자주 눌렀어요");
                        // 카카오로 넘기는 필터가 기억 쿠키 필터보다 앞이라, 세션이 끝난 손님은 여기서 먼저 알아봐야 자리가 옮겨진다
                        if (req.getSession(false) == null) rememberMe.autoLogin(req, res);
                    }
                } catch (ResponseStatusException e) {
                    res.sendRedirect("/login?error");
                    return;
                }
                chain.doFilter(req, res);
            }
        };
    }

    // DB 화면(/h2-console). 로컬에서 H2_CONSOLE=true 로 켰을 때만 이 길이 생긴다(배포에서는 꺼져 있어 주소가 없다).
    // H2 화면은 틀(frame)과 인라인 스크립트를 써서 위 CSP 아래서는 "No Javascript" 에서 멈춘다. 그래서 이 길만 따로 둔다
    @Bean
    @Order(1)
    @ConditionalOnBooleanProperty("spring.h2.console.enabled")
    SecurityFilterChain h2ConsoleChain(HttpSecurity http) throws Exception {
        http.securityMatcher(PathPatternRequestMatcher.withDefaults().matcher("/h2-console/**"))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        return http.build();
    }

    // 손님이던 브라우저가 카카오로 로그인하면 손님으로 한 것을 옮기고 손님 기억 토큰은 지운다
    private static AuthenticationSuccessHandler kakaoSuccess(PersistentTokenRepository tokens,
            OAuth2AuthorizedClientService authorizedClients, ApplicationEventPublisher events) {
        return (req, res, authentication) -> {
            // 로그인 토큰은 이름을 읽은 뒤로는 안 쓴다. 두면 로그인한 사람 수만큼 메모리에 남는다(카톡 보내기 토큰은 "kakao-talk")
            authorizedClients.removeAuthorizedClient("kakao", authentication.getName());
            var session = req.getSession(false);
            var guest = session == null ? null : (String) session.getAttribute(GuestService.GUEST_SESSION_KEY);
            if (guest != null) {
                session.removeAttribute(GuestService.GUEST_SESSION_KEY);
                events.publishEvent(new GuestUpgraded(guest, authentication.getName()));
                tokens.removeUserTokens(guest);
            }
            res.sendRedirect("/login/done");
        };
    }

    // 실패 까닭을 남긴다(키 값은 안 찍힌다). 예: invalid_client = 콘솔 Client Secret 이 켜져 있는데 서버에 없음,
    // authorization_request_not_found = 로그인 도중 서버가 다시 켜져 세션이 사라짐.
    // 까닭은 주소(?error=...)에서 온 글이라 누구나 적을 수 있다. 줄바꿈을 넣어 가짜 로그 줄을 만들지 못하게 한 줄 200자로 남긴다
    private static AuthenticationFailureHandler kakaoFailure() {
        return (req, res, ex) -> {
            log.warn("카카오 로그인 실패: {}", LogFormatUtils.formatValue(ex.getMessage(), 200, true));
            // 이미 들어와 있는 사람이 카톡 보내기 동의만 취소했으면 로그인은 그대로다. 보던 방으로 돌려보낸다
            var session = req.getSession(false);
            var loggedIn = session != null
                    && session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) != null;
            res.sendRedirect(loggedIn ? "/login/done" : "/login?error");
        };
    }
}
