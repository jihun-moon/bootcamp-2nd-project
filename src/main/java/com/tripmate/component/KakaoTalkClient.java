package com.tripmate.component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 카카오톡 "친구에게 메시지 보내기". 회사 채널이 보내는 알림톡(사업자 필요)과 달리 로그인한 본인 이름으로 간다.
// 카카오 심사를 받기 전에는 콘솔 [앱] > [멤버]에 넣은 사람끼리만 되고 하루 30건까지다.
// 받는 사람도 카톡 친구이고 친구 목록에 동의했어야 카카오가 목록에 넣어 준다
@Component
public class KakaoTalkClient {

    private static final Logger log = LoggerFactory.getLogger(KakaoTalkClient.class);

    // application.yaml 의 registration 이름. 친구 목록·메시지 동의를 더 받은 로그인이다
    private static final String REGISTRATION = "kakao-talk";
    // 동의 화면에서 친구 목록이나 메시지를 빼고 넘어왔을 때 카카오가 주는 오류 번호(-402 insufficient scopes)
    private static final String NEEDS_CONSENT = "\"code\":-402";
    private static final String FRIENDS_URL = "https://kapi.kakao.com/v1/api/talk/friends?limit=100";
    private static final String SEND_URL = "https://kapi.kakao.com/v1/api/talk/friends/message/default/send";
    // 카카오가 한 번에 받는 사람 수
    private static final int MAX_RECEIVERS = 5;

    // { "elements": [ { "id": 4000000001, "uuid": "abcdefg0001", "profile_nickname": "민지" } ] }
    // id 는 카카오 회원번호라 우리 loginId("kakao:4000000001")와 짝이 맞는다
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Friend(long id, String uuid) {
        String loginId() { return "kakao:" + id; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Friends(List<Friend> elements) {
    }

    // { "successful_receiver_uuids": ["abcdefg0001"] }
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Sent(@JsonProperty("successful_receiver_uuids") List<String> uuids) {
    }

    private final RestTemplate restTemplate;
    private final JsonMapper jsonMapper;
    private final OAuth2AuthorizedClientService authorizedClients;
    private final boolean enabled;

    public KakaoTalkClient(RestTemplate restTemplate, JsonMapper jsonMapper,
                           OAuth2AuthorizedClientService authorizedClients,
                           @Value("${tripmate.kakao.talk}") boolean enabled) {
        this.restTemplate = restTemplate;
        this.jsonMapper = jsonMapper;
        this.authorizedClients = authorizedClients;
        this.enabled = enabled;
    }

    // 손님은 뺀다. 동의 화면을 거치면 카카오 계정으로 바뀌어 손님으로 들어온 방을 잃는다
    public boolean isAvailable() {
        var login = SecurityContextHolder.getContext().getAuthentication();
        return enabled && login != null && !login.getName().startsWith("guest:");
    }

    // 지금 로그인한 사람이 카톡 보내기에 동의했나
    public boolean isConnected() {
        return isAvailable() && myToken() != null;
    }

    // 탈퇴하면 메모리에 둔 토큰도 지운다. 토큰은 DB 에 적지 않아 서버를 다시 켜도 사라진다
    public void disconnect(String loginId) {
        authorizedClients.removeAuthorizedClient(REGISTRATION, loginId);
    }

    // 지금 로그인한 사람이 보낸다(남의 이름으로는 못 보낸다). 실제로 간 사람의 loginId 를 돌려준다.
    // 빈 Optional = 아직 동의하지 않았거나 토큰(6시간)이 끝나 다시 동의 화면을 거쳐야 한다
    public Optional<Set<String>> send(Collection<String> receiverLoginIds, String text, String url) {
        var token = myToken();
        if (token == null) return Optional.empty();
        if (receiverLoginIds.isEmpty()) return Optional.of(Set.of());
        var delivered = new HashSet<String>();
        try {
            var friends = findFriends(token, receiverLoginIds);
            for (int i = 0; i < friends.size(); i += MAX_RECEIVERS) {
                var group = friends.subList(i, Math.min(i + MAX_RECEIVERS, friends.size()));
                delivered.addAll(sendTo(token, group, text, url));
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            return Optional.empty();
        } catch (RestClientException e) {
            if (e.getMessage() != null && e.getMessage().replace(" ", "").contains(NEEDS_CONSENT)) {
                return Optional.empty();
            }
            // 앱 멤버가 아님(-5), 하루 한도 넘음(-532) 같은 것. 앱 안의 콕은 이미 갔으니 카톡만 빠진다
            log.warn("카카오톡 메시지 실패: {}", e.getMessage());
        }
        return Optional.of(delivered);
    }

    private OAuth2AccessToken myToken() {
        var loginId = SecurityContextHolder.getContext().getAuthentication().getName();
        var client = authorizedClients.loadAuthorizedClient(REGISTRATION, loginId);
        if (client == null) return null;
        var token = client.getAccessToken();
        var expired = token.getExpiresAt() == null || token.getExpiresAt().isBefore(Instant.now());
        return expired ? null : token;
    }

    private List<Friend> findFriends(OAuth2AccessToken token, Collection<String> loginIds) {
        var request = new HttpEntity<>(headers(token));
        var friends = restTemplate.exchange(FRIENDS_URL, HttpMethod.GET, request, Friends.class).getBody();
        if (friends == null || friends.elements() == null) return List.of();
        return friends.elements().stream().filter(friend -> loginIds.contains(friend.loginId())).toList();
    }

    private List<String> sendTo(OAuth2AccessToken token, List<Friend> friends, String text, String url) {
        var link = Map.of("web_url", url, "mobile_web_url", url);
        var template = Map.of("object_type", "text", "text", text, "link", link, "button_title", "열어 보기");
        var form = new LinkedMultiValueMap<String, String>();
        form.add("receiver_uuids", jsonMapper.writeValueAsString(friends.stream().map(Friend::uuid).toList()));
        form.add("template_object", jsonMapper.writeValueAsString(template));
        var headers = headers(token);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        var sent = restTemplate.postForObject(SEND_URL, new HttpEntity<>(form, headers), Sent.class);
        var uuids = sent == null || sent.uuids() == null ? List.<String>of() : sent.uuids();
        return friends.stream().filter(friend -> uuids.contains(friend.uuid())).map(Friend::loginId).toList();
    }

    private static HttpHeaders headers(OAuth2AccessToken token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token.getTokenValue());
        return headers;
    }
}
