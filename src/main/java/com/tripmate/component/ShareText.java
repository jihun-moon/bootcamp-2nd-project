package com.tripmate.component;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Pattern;

// 앱의 "공유" 단추로 복사한 글을 그대로 붙여 넣어도 되게 링크와 숙소 이름을 뽑는다.
// 네이버 지도는 미리보기 요청을 막아서(429) 이름은 공유 글에서만 알 수 있다. 글 꼴(2026-11-21 확인):
//   [네이버 지도]\n가평 숲속독채\n경기 가평군 북면 ...\nhttps://naver.me/xxxx
//   [카카오맵] 가평펜션\n경기 가평군 북면 가화로 1477\nhttps://kko.to/xxxx
//   https://www.airbnb.co.kr/rooms/123   (링크만 붙여 넣은 것)
public record ShareText(String url, String name) {

    // 한글이 링크에 바로 붙어 오기도 해서("...xxxx가평펜션") 한글에서 끊는다
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"'\\u3131-\\uD7A3]+");
    private static final Pattern APP_TAG = Pattern.compile("^\\[[^\\]]{1,20}]\\s*");
    // 시·도 이름으로 시작하는 줄은 주소. 한 줄로 이어 붙어 오면("가평펜션 경기 가평군 ...") 이름 뒤 주소를 자른다
    private static final String REGION = "(서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|충청|전북|전남|전라|경북|경남|경상|제주)\\S*\\s";
    private static final Pattern ADDRESS = Pattern.compile("^" + REGION);
    private static final Pattern ADDRESS_AFTER = Pattern.compile("\\s" + REGION);
    private static final Pattern PHONE = Pattern.compile("^[\\d\\s()+-]{8,}$");
    private static final String TRAILING_PUNCTUATION = "[).,!]+$";
    private static final int MAX_NAME = 60;
    // "https://a.com/x", "bit.ly/3AbCdE", "(a.com)에서". 카톡이 누르는 링크로 바꿔 주는 글자들이다.
    // "J.Kim 님"이나 "제주.zip"을 링크로 보지 않게, 점 뒤가 흔한 도메인 끝이거나 / 가 이어질 때만
    private static final String DOMAIN_END = "com|net|org|kr|co|io|me|ly|gl|app|dev|site|shop|xyz|info|link|click"
            + "|store|online|biz|cc|icu|club|page|tk|cn|ru|cash|sbs";
    // 보통 낱말이기도 한 끝은 바로 앞이 영문·숫자 두 글자 이상일 때만. "가평.VIP룸"과 "A.to.Z"를 지우지 않게
    private static final String WORD_END = "to|top|vip|live|life|support|help|today|world|fun|pro|tv|us|ai|uk|jp";
    private static final Pattern ANY_LINK = Pattern.compile("(?i)https?://\\S+|(?:[a-z0-9가-힣-]+\\.)+"
            + "(?:(?:" + DOMAIN_END + "|(?<=[a-z0-9-]{2}\\.)(?:" + WORD_END + "))(?![a-z0-9])|[a-z]{2,}/)[^\\s)\\]]*");
    private static final int MAX_CARD_TITLE = 40;

    public static ShareText of(String pasted) {
        var link = URL.matcher(pasted);
        // 링크를 못 찾으면 붙여 넣은 글을 주소로 남기지 않는다("javascript:..." 같은 글이 숙소 주소로 저장되지 않게)
        if (!link.find()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숙소 링크(https://...)를 찾지 못했어요");
        var url = link.group().replaceAll(TRAILING_PUNCTUATION, "");
        String name = null;
        for (var line : pasted.replace(link.group(), "\n").split("\\R")) {
            var text = APP_TAG.matcher(line.strip()).replaceFirst("").strip();
            if (isNoise(text)) continue;
            var address = ADDRESS_AFTER.matcher(text);
            if (address.find()) text = text.substring(0, address.start());
            name = text.length() > MAX_NAME ? text.substring(0, MAX_NAME) : text;
            break;
        }
        return new ShareText(url, name);
    }

    // 다른 사람이 적은 링크를 우리 카드나 방장 이름의 카톡에 싣지 않는다. 받는 사람은 방장이나 TripMate 가 보낸 줄 안다
    public static String withoutLinks(String text) {
        return ANY_LINK.matcher(text).replaceAll("(링크는 방에서)");
    }

    // 카톡 미리보기 카드에 넣는 방 이름. 방 이름에 "환급금 신청 ..." 같은 긴 글을 적어 우리 카드로 뿌리지 못하게 짧게 자른다
    public static String cardTitle(String tripTitle) {
        var title = withoutLinks(tripTitle).replaceAll("\\s+", " ").strip();
        if (title.length() <= MAX_CARD_TITLE) return title;
        // 이모지는 글자 두 칸이라 그 사이를 자르면 깨진 글자가 남는다
        var end = Character.isHighSurrogate(title.charAt(MAX_CARD_TITLE - 1)) ? MAX_CARD_TITLE - 1 : MAX_CARD_TITLE;
        return title.substring(0, end) + "…";
    }

    // 이름이 아닌 줄: 빈 줄, 주소, 전화번호, 앱이 붙이는 안내 글
    private static boolean isNoise(String text) {
        return text.isEmpty() || ADDRESS.matcher(text).find() || PHONE.matcher(text).matches()
                || text.contains("확인해 보세요") || text.contains("Check out");
    }
}
