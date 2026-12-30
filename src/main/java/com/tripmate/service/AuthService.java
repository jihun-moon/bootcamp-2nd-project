package com.tripmate.service;

import com.tripmate.component.KakaoTalkClient;
import com.tripmate.entity.AppUser;
import com.tripmate.repository.AppUserRepository;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 탈퇴. 개인정보는 목적을 다하면 지워야 해서 사용자가 언제든 스스로 지울 수 있게 한다
@Service
public class AuthService {

    private final TripService tripService;
    private final AppUserRepository appUserRepository;
    private final PersistentTokenRepository tokens;
    private final KakaoTalkClient kakaoTalk;
    private final TransactionTemplate transaction;

    public AuthService(TripService tripService, AppUserRepository appUserRepository, PersistentTokenRepository tokens,
                       KakaoTalkClient kakaoTalk, TransactionTemplate transaction) {
        this.tripService = tripService;
        this.appUserRepository = appUserRepository;
        this.tokens = tokens;
        this.kakaoTalk = kakaoTalk;
        this.transaction = transaction;
    }

    // 스스로 탈퇴. 우리 것을 다 지운 뒤에 카카오 연결을 끊는다. 카카오가 느리거나 실패해도 탈퇴는 끝나 있게
    public void withdraw(AppUser user) {
        deleteAccount(user);
        kakaoTalk.unlink(user.getLoginId());
    }

    // 카카오 쪽에서 연결을 끊었을 때(카카오계정 탈퇴, "연결된 서비스 관리"에서 끊기) 우리도 탈퇴로 처리한다.
    // 카카오로만 들어오는 계정이라 연결이 끊기면 다시 쓸 길이 없다. 이미 지운 사람이면 아무것도 안 한다
    public void withdrawKakao(String kakaoUserId) {
        appUserRepository.findByLoginId("kakao:" + kakaoUserId).ifPresent(this::deleteAccount);
    }

    // 방 정리 → 로그인 기억 토큰 → 계정(닉네임·프로필 사진 주소) 차례로 지운다. 한 트랜잭션이라 중간에 실패하면 그대로 남는다
    private void deleteAccount(AppUser user) {
        transaction.executeWithoutResult(status -> {
            tripService.leaveAllTrips(user);
            tokens.removeUserTokens(user.getLoginId());
            appUserRepository.delete(user);
        });
        kakaoTalk.forgetTokens(user.getLoginId());
    }
}
