package com.tripmate.config;

import com.tripmate.component.KakaoTalkClient;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.security.Principal;

// 모든 화면이 같이 쓰는 값.
// baseUrl: 카톡·문자 미리보기의 og:image 는 "https://…/img/og.jpg" 처럼 전체 주소여야 해서
// 상대 주소(@{/img/og.jpg})로는 안 뜬다. 배포에서 앞단 프록시를 거치면 FORWARD_HEADERS=framework 로 https 가 맞게 나온다
@ControllerAdvice
public class SiteInfo {

    private final KakaoTalkClient kakaoTalk;

    public SiteInfo(KakaoTalkClient kakaoTalk) {
        this.kakaoTalk = kakaoTalk;
    }

    @ModelAttribute("baseUrl")
    public String baseUrl() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    // 카톡으로 바로 보내기: "off" 서버에서 꺼 뒀거나 손님, "ask" 아직 동의 안 함, "on" 바로 보낼 수 있음
    @ModelAttribute("kakaoTalk")
    public String kakaoTalk() {
        if (!kakaoTalk.isAvailable()) return "off";
        return kakaoTalk.isConnected() ? "on" : "ask";
    }

    // 로그인 전후로 다른 단추·글은 서버가 처음부터 맞게 그린다. 화면이 /api/me 로 물어 바꾸면 새로고침마다 깜빡인다
    @ModelAttribute("loggedIn")
    public boolean loggedIn(Principal principal) {
        return principal != null;
    }
}
