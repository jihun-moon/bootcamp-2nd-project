package com.tripmate.controller;

import com.tripmate.component.CurrentUser;
import com.tripmate.component.KakaoTalkClient;
import com.tripmate.service.AuthService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {

    // application.yaml 이 키가 없을 때 넣는 값. 이때는 카카오 버튼을 숨긴다
    private static final String UNSET = "unset";

    private final CurrentUser currentUser;
    private final AuthService authService;
    private final KakaoTalkClient kakaoTalk;
    private final boolean kakaoReady;

    public AuthController(CurrentUser currentUser, AuthService authService, KakaoTalkClient kakaoTalk,
            @Value("${spring.security.oauth2.client.registration.kakao.client-id}") String kakaoClientId) {
        this.currentUser = currentUser;
        this.authService = authService;
        this.kakaoTalk = kakaoTalk;
        this.kakaoReady = !UNSET.equals(kakaoClientId);
    }

    public record Me(Long id, String nickname, boolean guest) {
    }

    public record Options(boolean kakao) {
    }

    // GET: /api/me   로그인 안 했으면 401
    @GetMapping("/me")
    public ResponseEntity<Me> me() {
        var user = currentUser.get();
        return ResponseEntity.ok(new Me(user.getId(), user.getNickname(), user.isGuest()));
    }

    // DELETE: /api/me   탈퇴. 지운 뒤 세션과 로그인 기억 쿠키를 끊는다(logout 이 RememberMeServices 까지 부른다)
    @DeleteMapping("/me")
    public ResponseEntity<Void> withdraw(HttpServletRequest request) throws ServletException {
        authService.withdraw(currentUser.get());
        request.logout();
        return ResponseEntity.noContent().build();
    }

    // DELETE: /api/me/kakao-talk   카톡으로 알림 받기 끄기. 카카오가 답을 안 주면 503
    @DeleteMapping("/me/kakao-talk")
    public ResponseEntity<Void> turnOffKakaoTalk() {
        currentUser.get();
        var done = kakaoTalk.turnOff();
        return ResponseEntity.status(done ? HttpStatus.NO_CONTENT : HttpStatus.SERVICE_UNAVAILABLE).build();
    }

    // GET: /api/auth/options   로그인 화면이 어떤 버튼을 보여 줄지 고른다
    @GetMapping("/auth/options")
    public ResponseEntity<Options> options() {
        return ResponseEntity.ok(new Options(kakaoReady));
    }
}
