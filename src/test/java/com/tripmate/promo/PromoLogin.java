package com.tripmate.promo;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

// 소개 페이지 화면 찍기 전용(build/promo/tour.mjs 가 src/test 에 잠깐 복사해 쓰고 지운다).
// bootTestRun + promo 프로필에서만 뜬다. 서비스(src/main)에는 없다
@Controller
@Profile("promo")
public class PromoLogin {

    // GET /promo-login?name=민지&next=/trips/2   TestTripData 의 test:이름 계정으로 세션을 만든다
    @GetMapping("/promo-login")
    public String login(@RequestParam String name, @RequestParam(defaultValue = "/") String next, HttpServletRequest req) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("test:" + name, null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
        req.getSession(true).setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return "redirect:" + (next.startsWith("/") ? next : "/");
    }
}
