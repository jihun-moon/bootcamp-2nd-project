package com.tripmate.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

// 개인정보처리방침·이용약관. 카카오 로그인 검수와 첫 화면 바닥 링크가 이 주소를 가리킨다
@Controller
public class LegalPageController {

    // GET: /privacy   맨 아래에 탈퇴 단추(로그인했을 때만 legal.js 가 보인다)
    @GetMapping("/privacy")
    public String privacy() {
        return "legal/privacy";
    }

    // GET: /terms
    @GetMapping("/terms")
    public String terms() {
        return "legal/terms";
    }
}
