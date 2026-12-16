package com.tripmate.controller;

import com.tripmate.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

// 카카오 연결 해제 웹훅. 카카오 콘솔 [앱] > [웹훅] > [연결 해제 웹훅]에 {서버 주소}/kakao/unlink 를 넣는다.
// 카카오가 대표 어드민 키를 머리글에 실어 보내므로 그 키가 맞을 때만 지운다. 키가 없는 서버에서는 이 주소가 없는 것처럼 404
@RestController
public class KakaoUnlinkController {

    private static final String UNSET = "unset";

    private final AuthService authService;
    private final String adminKey;

    public KakaoUnlinkController(AuthService authService,
            @Value("${tripmate.kakao.admin-key}") String adminKey) {
        this.authService = authService;
        this.adminKey = adminKey;
    }

    // POST: /kakao/unlink  app_id=1659459&user_id=4000000001&referrer_type=UNLINK_FROM_APPS
    //       Authorization: KakaoAK {대표 어드민 키}   (GET 으로 같은 값을 물음표 뒤에 실어 오기도 한다)
    @RequestMapping(value = "/kakao/unlink", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Void> unlink(@RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam("user_id") String userId) {
        if (adminKey.isBlank() || UNSET.equals(adminKey)) {
            return ResponseEntity.notFound().build();
        }
        if (!sameText(authorization, "KakaoAK " + adminKey)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        authService.withdrawKakao(userId);
        // 카카오는 3초 안에 200 을 받아야 한다. 없는 사람이어도 200
        return ResponseEntity.ok().build();
    }

    // 글자 하나씩 견주다 처음 틀린 곳에서 멈추면 걸린 시간으로 키를 짐작할 수 있어서, 끝까지 견주는 isEqual 을 쓴다
    private static boolean sameText(String given, String expected) {
        if (given == null) {
            return false;
        }
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
    }
}
