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
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

// 카카오톡 "친구에게 메시지 보내기". 회사 채널이 보내는 알림톡(사업자 필요)과 달리 로그인한 본인 이름으로 간다.
// 카카오 심사를 받기 전에는 콘솔 [앱] > [멤버]에 넣은 사람끼리만 되고 하루 30건까지다.
// 받는 사람도 카톡 친구이고 친구 목록에 동의했어야 카카오가 목록에 넣어 준다
@Component
public class KakaoTalkClient {

    private static final Logger log = LoggerFactory.getLogger(KakaoTalkClient.class);

    // application.yaml 의 registration 이름. 친구 목록·메시지 동의를 더 받은 로그인이다
    private static final String REGISTRATION = "kakao-talk";
    // 보통 카카오 로그인. 여기 토큰은 쓰지 않지만 스프링이 로그인 때마다 메모리에 넣어 둔다
    private static final String LOGIN_REGISTRATION = "kakao";
    // 동의 화면에서 친구 목록이나 메시지를 빼고 넘어왔을 때 카카오가 주는 오류 번호(-402 insufficient scopes)
    private static final String NEEDS_CONSENT = "\"code\":-402";
    private static final String FRIENDS_URL = "https://kapi.kakao.com/v1/api/talk/friends?limit=100";
    private static final String SEND_URL = "https://kapi.kakao.com/v1/api/talk/friends/message/default/send";
    // 나에게 보내기. 친구 목록에는 내가 없어서 내 것은 이 길로 간다
    private static final String SEND_ME_URL = "https://kapi.kakao.com/v2/api/talk/memo/default/send";
    // 동의 철회. 받는 사람이 "친구 목록" 동의를 거두면 카카오가 친구 목록에서 빼 줘서 카톡이 더 안 온다
    private static final String REVOKE_URL = "https://kapi.kakao.com/v2/user/revoke/scopes";
    private static final String TALK_SCOPES = "[\"friends\",\"talk_message\"]";
    // 연결 해제. 카카오는 서비스에서 탈퇴할 때 꼭 부르라고 한다. 동의와 토큰이 카카오 쪽에서도 없어진다
    private static final String UNLINK_URL = "https://kapi.kakao.com/v1/user/unlink";
    private static final String UNSET = "unset";
    // 카카오 텍스트 메시지 글자 한도
    private static final int MAX_TEXT = 200;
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
    private final AuthorizedClientServiceOAuth2AuthorizedClientManager tokenRefresher;
    private final boolean enabled;
    private final String adminKey;

    public KakaoTalkClient(RestTemplate restTemplate, JsonMapper jsonMapper,
                           OAuth2AuthorizedClientService authorizedClients, ClientRegistrationRepository registrations,
                           @Value("${tripmate.kakao.talk}") boolean enabled,
                           @Value("${tripmate.kakao.admin-key}") String adminKey) {
        this.restTemplate = restTemplate;
        this.jsonMapper = jsonMapper;
        this.authorizedClients = authorizedClients;
        this.enabled = enabled;
        this.adminKey = adminKey;
        this.tokenRefresher =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, authorizedClients);
        this.tokenRefresher.setAuthorizedClientProvider(
                OAuth2AuthorizedClientProviderBuilder.builder().refreshToken().build());
    }

    // 손님은 뺀다. 동의 화면을 거치면 카카오 계정으로 바뀌어 손님으로 들어온 방을 잃는다
    public boolean isAvailable() {
        var login = SecurityContextHolder.getContext().getAuthentication();
        return enabled && login != null && !login.getName().startsWith("guest:");
    }

    // 지금 로그인한 사람이 카톡 보내기에 동의했나
    public boolean isConnected() {
        return isAvailable() && isConnected(myLoginId());
    }

    // 화면을 그릴 때마다 불러서 카카오에는 묻지 않는다. 토큰이 지났어도 갱신 토큰(두 달)이 있으면 켜진 것으로 본다
    public boolean isConnected(String loginId) {
        if (!enabled) return false;
        var client = authorizedClients.loadAuthorizedClient(REGISTRATION, loginId);
        return client != null && (client.getRefreshToken() != null || !isExpired(client.getAccessToken()));
    }

    // 탈퇴하면 메모리에 둔 토큰도 지운다. 토큰은 DB 에 적지 않아 서버를 다시 켜도 사라진다
    public void forgetTokens(String loginId) {
        authorizedClients.removeAuthorizedClient(REGISTRATION, loginId);
        authorizedClients.removeAuthorizedClient(LOGIN_REGISTRATION, loginId);
    }

    // 스스로 탈퇴한 사람의 카카오 연결을 끊는다. 실패해도 우리 쪽 탈퇴는 이미 끝났다. 그때는 본인이 카카오계정에서 끊을 수 있다
    public void unlink(String loginId) {
        if (!loginId.startsWith("kakao:") || UNSET.equals(adminKey)) return;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("target_id_type", "user_id");
        form.add("target_id", loginId.substring("kakao:".length()));
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "KakaoAK " + adminKey);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        try {
            restTemplate.postForObject(UNLINK_URL, new HttpEntity<>(form, headers), String.class);
        } catch (RestClientException e) {
            log.warn("카카오 연결 해제 실패: {}", e.getMessage());
        }
    }

    // 지금 로그인한 사람의 카톡 알림을 끈다. 우리 쪽 토큰만 지우면 친구가 보낸 카톡은 계속 와서 카카오 동의까지 거둔다.
    // 카카오가 거절하면 false 이고 켜진 채로 둔다
    public boolean turnOff() {
        var token = freshToken(myLoginId());
        if (token == null) return false;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("scopes", TALK_SCOPES);
        var headers = headers(token);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        try {
            restTemplate.postForObject(REVOKE_URL, new HttpEntity<>(form, headers), String.class);
        } catch (RestClientException e) {
            log.warn("카카오톡 동의 철회 실패: {}", e.getMessage());
            return false;
        }
        authorizedClients.removeAuthorizedClient(REGISTRATION, myLoginId());
        return true;
    }

    // 지금 로그인한 사람이 여럿에게 같은 글을 보낸다
    public Optional<Set<String>> send(Collection<String> receiverLoginIds, String text, String url) {
        var textByLoginId = receiverLoginIds.stream().collect(Collectors.toMap(loginId -> loginId, loginId -> text));
        return sendAs(myLoginId(), textByLoginId, url);
    }

    // senderLoginId 의 이름으로 사람마다 다른 글을 보낸다. 동의해 둔 사람의 이름으로만 간다.
    // 때맞춰 보내기는 방장이 화면을 안 열었을 때 돌아서 보내는 사람을 인자로 받는다.
    // 실제로 간 사람의 loginId 를 돌려준다. 빈 Optional = 동의 화면을 (다시) 거쳐야 한다
    public Optional<Set<String>> sendAs(String senderLoginId, Map<String, String> textByLoginId, String url) {
        var token = freshToken(senderLoginId);
        if (token == null) return Optional.empty();
        if (textByLoginId.isEmpty()) return Optional.of(Set.of());
        var delivered = new HashSet<String>();
        try {
            var myText = textByLoginId.get(senderLoginId);
            if (myText != null) {
                restTemplate.postForObject(SEND_ME_URL, form(token, myText, url), String.class);
                delivered.add(senderLoginId);
            }
            // 나 말고 받을 사람이 없으면 친구 목록도 읽지 않는다
            if (myText != null && textByLoginId.size() == 1) return Optional.of(delivered);
            // 글이 같은 친구끼리 묶어 부르는 횟수를 줄인다
            var friendsByText = findFriends(token, textByLoginId.keySet()).stream()
                    .collect(Collectors.groupingBy(friend -> textByLoginId.get(friend.loginId())));
            for (var entry : friendsByText.entrySet()) {
                delivered.addAll(sendInGroups(token, entry.getValue(), entry.getKey(), url));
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

    private static String myLoginId() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }

    // 접근 토큰은 6시간이면 끝난다. 끝났으면 갱신 토큰으로 새로 받는다. 갱신도 안 되면 null
    private OAuth2AccessToken freshToken(String loginId) {
        if (!isConnected(loginId)) return null;
        try {
            var client = tokenRefresher.authorize(
                    OAuth2AuthorizeRequest.withClientRegistrationId(REGISTRATION).principal(loginId).build());
            return client == null || isExpired(client.getAccessToken()) ? null : client.getAccessToken();
        } catch (OAuth2AuthorizationException e) {
            log.warn("카카오톡 토큰 갱신 실패: {}", e.getMessage());
            return null;
        }
    }

    private static boolean isExpired(OAuth2AccessToken token) {
        return token.getExpiresAt() == null || token.getExpiresAt().isBefore(Instant.now());
    }

    private List<Friend> findFriends(OAuth2AccessToken token, Collection<String> loginIds) {
        var request = new HttpEntity<>(headers(token));
        var friends = restTemplate.exchange(FRIENDS_URL, HttpMethod.GET, request, Friends.class).getBody();
        if (friends == null || friends.elements() == null) return List.of();
        return friends.elements().stream().filter(friend -> loginIds.contains(friend.loginId())).toList();
    }

    private List<String> sendInGroups(OAuth2AccessToken token, List<Friend> friends, String text, String url) {
        var delivered = new ArrayList<String>();
        for (int i = 0; i < friends.size(); i += MAX_RECEIVERS) {
            var group = friends.subList(i, Math.min(i + MAX_RECEIVERS, friends.size()));
            var request = form(token, text, url);
            request.getBody().add("receiver_uuids",
                    jsonMapper.writeValueAsString(group.stream().map(Friend::uuid).toList()));

            var sent = restTemplate.postForObject(SEND_URL, request, Sent.class);
            var uuids = sent == null || sent.uuids() == null ? List.<String>of() : sent.uuids();
            group.stream().filter(friend -> uuids.contains(friend.uuid())).map(Friend::loginId).forEach(delivered::add);
        }
        return delivered;
    }

    private HttpEntity<LinkedMultiValueMap<String, String>> form(OAuth2AccessToken token, String text, String url) {
        var shortText = text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT - 1) + "…";
        var link = Map.of("web_url", url, "mobile_web_url", url);
        var template = Map.of("object_type", "text", "text", shortText, "link", link, "button_title", "열어 보기");
        var form = new LinkedMultiValueMap<String, String>();
        form.add("template_object", jsonMapper.writeValueAsString(template));
        var headers = headers(token);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        return new HttpEntity<>(form, headers);
    }

    private static HttpHeaders headers(OAuth2AccessToken token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token.getTokenValue());
        return headers;
    }
}
