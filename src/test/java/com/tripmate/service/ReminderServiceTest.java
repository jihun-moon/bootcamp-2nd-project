package com.tripmate.service;

import com.tripmate.dto.CarDto;
import com.tripmate.dto.SettleDto;
import com.tripmate.dto.ShoppingDto;
import com.tripmate.entity.AppUser;
import com.tripmate.entity.Assignment;
import com.tripmate.entity.CourseStop;
import com.tripmate.entity.Member;
import com.tripmate.entity.Stay;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.Role;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.AssignmentRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.CourseStopRepository;
import com.tripmate.repository.NudgeRepository;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.RoleRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

// 때맞춰 카톡 보내기. 1월 15~17일 여행, 재현(방장)·민지·도윤. 카카오 자리에는 가짜가 답하고 나간 글을 모아 본다
@SpringBootTest(properties = "tripmate.kakao.talk=true")
@Transactional
class ReminderServiceTest {

    private static final LocalDate START = LocalDate.of(2027, 1, 15);
    private static final LocalDate END = LocalDate.of(2027, 1, 17);
    private static final long HOST_KAKAO_ID = 4100000001L;

    @Autowired
    ReminderService reminderService;
    @Autowired
    CarService carService;
    @Autowired
    ShoppingService shoppingService;
    @Autowired
    SettleService settleService;
    @Autowired
    TripRepository trips;
    @Autowired
    MemberRepository members;
    @Autowired
    AppUserRepository users;
    @Autowired
    RoleRepository roles;
    @Autowired
    AssignmentRepository assignments;
    @Autowired
    NudgeRepository nudges;
    @Autowired
    StayRepository stays;
    @Autowired
    CourseStopRepository courses;
    @Autowired
    RestTemplate restTemplate;
    @Autowired
    OAuth2AuthorizedClientService authorizedClients;
    @Autowired
    ClientRegistrationRepository registrations;

    // 카카오로 나간 글. 받는 사람 uuid 와 단추 주소까지 한 줄에 든다
    private final List<String> sent = new ArrayList<>();
    private Trip trip;
    private Member host;
    private Member minji;
    private Member doyun;

    @BeforeEach
    void setUp() {
        trip = new Trip("겨울 펜션", "가평", START, END);
        host = trip.addMember(kakaoUser(HOST_KAKAO_ID, "재현"), "재현", true);
        minji = trip.addMember(kakaoUser(HOST_KAKAO_ID + 1, "민지"), "민지", false);
        doyun = trip.addMember(kakaoUser(HOST_KAKAO_ID + 2, "도윤"), "도윤", false);
        trip.updateMeet(LocalTime.of(10, 0), "합정역 2번 출구");
        trips.saveAndFlush(trip);
        roles.saveAll(Role.defaultsFor(trip));
        host.changeAutoTalk(true);
        connectHost();
        fakeKakao();
    }

    @AfterEach
    void disconnectHost() {
        authorizedClients.removeAuthorizedClient("kakao-talk", "kakao:" + HOST_KAKAO_ID);
    }

    private AppUser kakaoUser(long kakaoId, String name) {
        return users.save(new AppUser("kakao:" + kakaoId, name, null));
    }

    private void connectHost() {
        var now = Instant.now();
        var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "host-token", now,
                now.plus(Duration.ofHours(6)));
        var login = new TestingAuthenticationToken("kakao:" + HOST_KAKAO_ID, null);
        authorizedClients.saveAuthorizedClient(new OAuth2AuthorizedClient(
                registrations.findByRegistrationId("kakao-talk"), login.getName(), token), login);
    }

    private void fakeKakao() {
        var kakao = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(true).build();
        kakao.expect(ExpectedCount.manyTimes(), requestTo(startsWith("https://kapi.kakao.com/v1/api/talk/friends?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        { "elements": [ { "id": %d, "uuid": "uuid-minji" }, { "id": %d, "uuid": "uuid-doyun" } ] }
                        """.formatted(HOST_KAKAO_ID + 1, HOST_KAKAO_ID + 2), MediaType.APPLICATION_JSON));
        kakao.expect(ExpectedCount.manyTimes(), requestTo(endsWith("/friends/message/default/send")))
                .andExpect(this::keep)
                .andRespond(withSuccess("{ \"successful_receiver_uuids\": [] }", MediaType.APPLICATION_JSON));
        kakao.expect(ExpectedCount.manyTimes(), requestTo(endsWith("/memo/default/send")))
                .andExpect(this::keep)
                .andRespond(withSuccess("{ \"result_code\": 0 }", MediaType.APPLICATION_JSON));
    }

    private void keep(ClientHttpRequest request) {
        var body = ((MockClientHttpRequest) request).getBodyAsString();
        sent.add(URLDecoder.decode(body, StandardCharsets.UTF_8));
    }

    private CourseStop stop(int day, String name) {
        return new CourseStop(trip, day, CourseStop.Kind.PLAY, name, null,
                "https://place.map.kakao.com/1", 127.5, 37.8);
    }

    // 방장 것에는 친구 uuid 가 없다(나에게 보내기)
    private String textTo(String uuid) {
        return sent.stream().filter(body -> body.contains(uuid)).findFirst().orElse("");
    }

    private void makeDriver(Member member) {
        var driver = roles.findByTripIdOrderById(trip.getId()).stream()
                .filter(role -> role.getKind() == RoleKind.DRIVER).findFirst().orElseThrow();
        assignments.saveAndFlush(new Assignment(member, driver, List.of()));
    }

    @Test
    void 전날_저녁에는_사람마다_탈_차와_챙길_것이_간다() {
        makeDriver(minji);
        carService.updateMeet(trip.getId(), minji.getId(), new CarDto.MeetRequest(LocalTime.of(8, 30), "수원역 4번 출구"));
        shoppingService.addExtra(trip.getId(), doyun, new ShoppingDto.ExtraRequest("캠핑 의자", null, true, null));
        var chair = shoppingService.board(trip.getId()).extras().get(0);
        shoppingService.claimExtra(trip.getId(), doyun, chair.id(), new ShoppingDto.ClaimRequest(null));

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(1));

        assertThat(sent).hasSize(3);
        assertThat(textTo("uuid-minji")).contains("[겨울 펜션] 내일 출발이에요.", "태울 사람 재현, 도윤 · 오전 8:30 · 수원역 4번 출구")
                .doesNotContain("캠핑 의자");
        assertThat(textTo("uuid-doyun")).contains("민지 차 · 오전 8:30 · 수원역 4번 출구", "챙길 것: 캠핑 의자",
                "/trips/" + trip.getId());
    }

    @Test
    void 다른_사람이_모이는_곳에_적은_링크는_방장_이름의_카톡에_안_실린다() {
        makeDriver(minji);
        carService.updateMeet(trip.getId(), minji.getId(),
                new CarDto.MeetRequest(LocalTime.of(8, 30), "모임 취소! 환불은 https://bit.ly/3AbCdE"));

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(1));

        assertThat(textTo("uuid-doyun")).contains("환불은 (링크는 방에서)", "/trips/" + trip.getId()).doesNotContain("bit.ly");
    }

    @Test
    void 차에_태우는_곳만_적었으면_방_전체가_모이는_시간을_섞지_않는다() {
        makeDriver(minji);
        carService.updateMeet(trip.getId(), minji.getId(), new CarDto.MeetRequest(null, "수원역 4번 출구"));

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(1));

        assertThat(textTo("uuid-doyun")).contains("민지 차 · 수원역 4번 출구").doesNotContain("오전 10시");
    }

    @Test
    void 차를_안_타고_따로_가는_사람에게는_만나는_곳을_안_보낸다() {
        makeDriver(minji);
        carService.chooseCar(trip.getId(), doyun.getId(), null);

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(1));

        assertThat(textTo("uuid-doyun")).contains("내일 출발이에요.").doesNotContain("합정역");
    }

    @Test
    void 방장이_손으로_이미_알린_사람에게는_또_가지_않는다() {
        var today = START.minusDays(1);
        var byHand = new Nudge(trip, minji, Nudge.Kind.TRIP_SOON, "재현",
                today.atTime(15, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant());
        byHand.markTalked();
        nudges.saveAndFlush(byHand);

        reminderService.sendBeforeDeparture(trip.getId(), today);

        assertThat(textTo("uuid-minji")).isEmpty();
        assertThat(textTo("uuid-doyun")).contains("내일 출발이에요.");
    }

    @Test
    void 늦게_오는_사람은_자기가_오는_날에_맞춰_받는다() {
        doyun.changeDays(START.plusDays(1), null);

        reminderService.sendDepartureDay(trip.getId(), START);
        assertThat(textTo("uuid-minji")).contains("오늘 출발이에요!", "오전 10시 · 합정역 2번 출구");
        assertThat(textTo("uuid-doyun")).isEmpty();

        reminderService.sendBeforeDeparture(trip.getId(), START);
        assertThat(textTo("uuid-doyun")).contains("내일 합류하는 날이에요.").doesNotContain("합정역");
    }

    @Test
    void 아침_아홉_시_전에_모이면_당일_아침_카톡은_안_간다() {
        trip.updateMeet(LocalTime.of(7, 30), "합정역 2번 출구");

        reminderService.sendDepartureDay(trip.getId(), START);

        assertThat(sent).isEmpty();
    }

    @Test
    void 사흘_전에는_할_일이_남은_사람에게만_한_통으로_간다() {
        minji.finishSurvey();
        host.finishSurvey();
        settleService.setDues(trip.getId(), host, new SettleDto.DuesRequest(50000, host.getId()));
        settleService.markDues(trip.getId(), host, minji.getId());

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(3));

        assertThat(sent).hasSize(1);
        assertThat(textTo("uuid-doyun")).contains("이것만 남았어요.", "설문 1분, 회비 50,000원");
    }

    @Test
    void 사흘_전_카톡의_단추는_맨_앞_할_일_화면을_연다() {
        minji.finishSurvey();
        host.finishSurvey();
        stays.save(new Stay(trip, minji, "강변 펜션", "https://stay.example.com/1", null, null, Set.of()));

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(3));

        assertThat(textTo("uuid-minji")).contains("숙소 한 표", "/trips/" + trip.getId() + "/stays");
        assertThat(textTo("uuid-doyun")).contains("설문 1분, 숙소 한 표", "/trips/" + trip.getId() + "/survey");
    }

    @Test
    void 전날_저녁_카톡에_숙소와_첫날_코스가_든다() {
        doyun.changeDays(START.plusDays(1), null);
        courses.saveAll(List.of(stop(1, "서쪽 밥집"), stop(1, "하나로마트"), stop(2, "전망대")));

        reminderService.sendBeforeDeparture(trip.getId(), START.minusDays(1));

        assertThat(textTo("uuid-minji")).contains("첫날 코스: 서쪽 밥집 → 하나로마트").doesNotContain("전망대");
        assertThat(textTo("uuid-doyun")).isEmpty();
    }

    @Test
    void 다녀온_다음_날에는_보낼_돈이_남은_사람에게만_금액까지_간다() {
        shoppingService.addExtra(trip.getId(), minji, new ShoppingDto.ExtraRequest("장작", null, false, null));
        var firewood = shoppingService.board(trip.getId()).extras().get(0);
        shoppingService.claimExtra(trip.getId(), minji, firewood.id(), new ShoppingDto.ClaimRequest(30000));

        reminderService.sendMoneyLeft(trip.getId(), END.plusDays(1));

        assertThat(textTo("uuid-minji")).isEmpty();
        assertThat(textTo("uuid-doyun")).contains("민지 님에게 10,000원", "/receipt");
    }

    @Test
    void 끄거나_방장을_넘기거나_동의가_없으면_아무것도_안_간다() {
        host.changeAutoTalk(false);
        reminderService.sendDepartureDay(trip.getId(), START);

        host.changeAutoTalk(true);
        disconnectHost();
        reminderService.sendDepartureDay(trip.getId(), START);

        trip.handOver(host, minji);
        assertThat(host.isAutoTalk()).isFalse();
        assertThat(sent).isEmpty();
    }

    @Test
    void 켠_방_가운데_때가_가까운_방만_살핀다() {
        members.flush();
        assertThat(members.findAutoTalkTripIds(START, END)).contains(trip.getId());
        assertThat(members.findAutoTalkTripIds(START.minusDays(1), START.minusDays(5))).doesNotContain(trip.getId());
        assertThat(members.findAutoTalkTripIds(END.plusDays(9), END.plusDays(1))).doesNotContain(trip.getId());
    }
}
