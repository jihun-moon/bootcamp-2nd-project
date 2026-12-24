package com.tripmate.controller;

import com.tripmate.service.TripService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.security.Principal;

// 화면 틀만 돌려준다. 방 정보는 화면의 jQuery 가 /api/trips/{tripId} 로 읽는다(로그인·참여자 검사는 API 에서)
@Controller
public class TripPageController {

    private static final String UNSET = "unset";

    private final TripService tripService;
    private final String kakaoJsKey;

    public TripPageController(TripService tripService, @Value("${tripmate.kakao.js-key}") String kakaoJsKey) {
        this.tripService = tripService;
        this.kakaoJsKey = kakaoJsKey;
    }

    // GET: /   로그인 안 했으면 화면이 "내 여행방"을 부르지 않게 알려 준다(부르면 손님마다 401 이 남아 진짜 오류가 묻힌다)
    @GetMapping("/")
    public String home(Principal principal, Model model) {
        model.addAttribute("loggedIn", principal != null);
        return "index";
    }

    // GET: /demo   로그인 없이 둘러보는 읽기 전용 체험 방(예시 데이터, DB 안 씀)
    @GetMapping("/demo")
    public String demo() {
        return "trip/demo";
    }

    // GET: /trips/new
    @GetMapping("/trips/new")
    public String newTrip() {
        return "trip/new";
    }

    // GET: /join/3f9a1c2b7d4e   친구가 보낸 초대 링크
    // 카톡은 링크를 받으면 이 HTML 의 og 태그로 미리보기를 만든다(자바스크립트는 안 돈다). 그래서 방 이름을 서버에서 넣는다.
    // 초대 코드를 아는 사람은 어차피 들어올 수 있으니 방 이름 정도는 보여도 된다
    @GetMapping("/join/{inviteCode}")
    public String join(@PathVariable String inviteCode, Model model) {
        model.addAttribute("inviteCode", inviteCode);
        // 없는 코드면 화면이 처음부터 "잘못된 링크"를 그린다. 이름까지 적고 나서야 404 를 보지 않게
        var invite = tripService.invitePreview(inviteCode);
        model.addAttribute("inviteFound", invite.isPresent());
        invite.ifPresent(preview -> {
            model.addAttribute("ogTitle", preview.title());
            model.addAttribute("ogDescription", preview.description());
            model.addAttribute("ogImage", preview.image());
        });
        return "trip/join";
    }

    // GET: /trips/1/receipt   우리 여행 영수증(역할·1인 숙소비·교통비·규칙을 한 장으로). 데이터는 화면이 API 로 읽는다
    @GetMapping("/trips/{tripId}/receipt")
    public String receipt(@PathVariable Long tripId, Model model) {
        model.addAttribute("tripId", tripId);
        model.addAttribute("tab", "receipt");
        return "trip/receipt";
    }

    // GET: /trips/1
    @GetMapping("/trips/{tripId}")
    public String overview(@PathVariable Long tripId, Model model) {
        model.addAttribute("tripId", tripId);
        model.addAttribute("tab", "overview");
        if (!UNSET.equals(kakaoJsKey)) model.addAttribute("mapKey", kakaoJsKey);
        return "trip/overview";
    }
}
