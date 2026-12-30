package com.tripmate.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 앱 공유 글을 그대로 붙여 넣어도 링크와 이름이 나오는지. 글 꼴은 2026-11-21 각 앱 공유 단추로 확인한 것
class ShareTextTest {

    @Test
    void 네이버_지도_공유_글에서_이름과_링크를_뽑는다() {
        var share = ShareText.of("[네이버 지도]\n가평 숲속독채 펜션\n경기 가평군 북면 가화로 1477\n031-123-4567\nhttps://naver.me/5abcDEF");
        assertThat(share.url()).isEqualTo("https://naver.me/5abcDEF");
        assertThat(share.name()).isEqualTo("가평 숲속독채 펜션");
    }

    @Test
    void 카카오맵_공유_글은_꼬리표_뒤가_이름이다() {
        var share = ShareText.of("[카카오맵] 가평펜션\n경기 가평군 북면 가화로 1477\n\nhttps://kko.to/AbC123xyz");
        assertThat(share.url()).isEqualTo("https://kko.to/AbC123xyz");
        assertThat(share.name()).isEqualTo("가평펜션");
    }

    @Test
    void 줄바꿈이_빠져_한_줄로_와도_주소_앞까지가_이름이다() {
        var share = ShareText.of("[네이버 지도] 가평 숲속독채 펜션 경기 가평군 북면 가화로 1477 https://naver.me/5abcDEF");
        assertThat(share.name()).isEqualTo("가평 숲속독채 펜션");
        assertThat(share.url()).isEqualTo("https://naver.me/5abcDEF");
    }

    @Test
    void 링크만이거나_안내_문장이면_이름은_비운다() {
        assertThat(ShareText.of("https://www.airbnb.co.kr/rooms/123?check_in=2026-12-01").name()).isNull();
        var airbnb = ShareText.of("에어비앤비에서 이 숙소를 확인해 보세요! https://www.airbnb.co.kr/rooms/123.");
        assertThat(airbnb.url()).isEqualTo("https://www.airbnb.co.kr/rooms/123");
        assertThat(airbnb.name()).isNull();
    }

    @Test
    void 링크에_한글이_붙어_와도_끊는다() {
        assertThat(ShareText.of("https://kko.to/AbC가평펜션").url()).isEqualTo("https://kko.to/AbC");
    }

    @Test
    void 카카오맵_지도_주소는_장소_소개_페이지로_바꿔_읽는다() {
        assertThat(LinkPreview.placePage(URI.create("https://map.kakao.com/?itemId=12345565")))
                .isEqualTo(URI.create("https://place.map.kakao.com/12345565"));
        var other = URI.create("https://www.yeogi.com/domestic-accommodations/1?itemId=9");
        assertThat(LinkPreview.placePage(other)).isEqualTo(other);
    }

    @Test
    void 지도_앱_첫_화면_제목은_숙소_이름으로_쓰지_않는다() {
        var naverPlace = URI.create("https://map.naver.com/p/entry/place/1");
        var html = "<meta property=\"og:title\" content=\"네이버 지도\">"
                + "<meta property=\"og:image\" content=\"https://a/og-map.png\">";
        assertThat(LinkPreview.parse(html, naverPlace)).isEqualTo(LinkPreview.Result.EMPTY);
        // 네이버 지도는 제목 없이 기본 사진만 준다(2026-11-21)
        var untitled = "<meta property=\"og:image\" "
                + "content=\"https://ssl.pstatic.net/static/maps/assets/images/og-map-400x200.png\">";
        assertThat(LinkPreview.parse(untitled, naverPlace)).isEqualTo(LinkPreview.Result.EMPTY);
        var kakao = "<meta property=\"og:title\" content=\"가평펜션\">"
                + "<meta property=\"og:image\" content=\"//img1.kakaocdn.net/a.jpg\">"
                + "<title>가평펜션 | 카카오맵</title>";
        var result = LinkPreview.parse(kakao, URI.create("https://place.map.kakao.com/12345565"));
        assertThat(result.title()).isEqualTo("가평펜션");
        assertThat(result.imageUrl()).isEqualTo("https://img1.kakaocdn.net/a.jpg");
    }

    @Test
    void 카톡에_싣는_글에서는_남이_적은_링크를_뺀다() {
        assertThat(ShareText.withoutLinks("모임 취소! 환불은 https://bit.ly/3AbCdE 에서"))
                .isEqualTo("모임 취소! 환불은 (링크는 방에서) 에서");
        assertThat(ShareText.withoutLinks("재현 차 · 오전 8:30 · naver.me/5abc")).isEqualTo("재현 차 · 오전 8:30 · (링크는 방에서)");
        assertThat(ShareText.withoutLinks("kt-refund.com 확인")).isEqualTo("(링크는 방에서) 확인");
        // 바로 뒤에 한글이나 괄호가 붙어도 카톡은 링크로 건다
        assertThat(ShareText.withoutLinks("example.com에서 신청(example.kr)"))
                .isEqualTo("(링크는 방에서) 신청((링크는 방에서))");
        var plain = "[겨울 펜션 2.5] 내일 출발이에요.\n8.30 카페.봄 앞 · 삼겹살 3.4kg, 물 2.0L";
        assertThat(ShareText.withoutLinks(plain)).isEqualTo(plain);
    }

    @Test
    void 점이_든_이름은_링크가_아니다() {
        var names = "J.Kim 님에게 3만 원, Mr.Kim 생일, J.Park · 제주.zip · stay.oreum · 1.5L";
        assertThat(ShareText.withoutLinks(names)).isEqualTo(names);
        var plans = "2026.한국여행 · 10.한국시리즈 · 가평.VIP룸 · 가평.Top펜션 · A.to.Z · 1.한국 2.일본";
        assertThat(ShareText.withoutLinks(plans)).isEqualTo(plans);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pay-refund.live", "tax-kr.support", "gift-event.tv", "gift-event.us", "gift-event.ai",
            "refund.world", "refund.today", "refund.jp", "pay.help", "gift.fun", "kt.vip", "event.top", "bit.to"})
    void 새로_나온_도메인도_링크로_보고_뺀다(String link) {
        assertThat(ShareText.withoutLinks("환급은 " + link + " 에서")).isEqualTo("환급은 (링크는 방에서) 에서");
        assertThat(ShareText.withoutLinks("환급은 " + link + "/a?b=1 에서")).isEqualTo("환급은 (링크는 방에서) 에서");
    }

    @Test
    void 카드에_넣는_방_이름은_링크와_줄바꿈을_빼고_짧게_자른다() {
        assertThat(ShareText.cardTitle("겨울 펜션 2박 3일")).isEqualTo("겨울 펜션 2박 3일");
        assertThat(ShareText.cardTitle("환급금 미수령\n오늘까지 신청 https://kt-refund.example/a 인증"))
                .isEqualTo("환급금 미수령 오늘까지 신청 (링크는 방에서) 인증");
        assertThat(ShareText.cardTitle("가".repeat(100))).isEqualTo("가".repeat(40) + "…");
        // 이모지는 글자 두 칸이라 40번째에 걸리면 통째로 뺀다
        assertThat(ShareText.cardTitle("가".repeat(39) + "🎉🎉")).isEqualTo("가".repeat(39) + "…");
    }

    @Test
    void 링크가_없으면_붙여_넣은_글을_주소로_남기지_않는다() {
        assertThatThrownBy(() -> ShareText.of("javascript:alert(1)//https://가"))
                .isInstanceOf(ResponseStatusException.class);
    }
}
