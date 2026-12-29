package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.component.FuelPriceClient;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.entity.Stay;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 예시 방(id 1, 8명). 카카오·오피넷은 가짜로 바꿔 인터넷 없이 돈다.
// 가짜 길: 편도 100km, 2시간 10분, 통행료 5,000원. 휘발유 1,700원/L, 연비 12km/L(application.yaml)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TravelTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    StayRepository stayRepository;

    @Autowired
    TripRepository tripRepository;

    @MockitoBean
    KakaoMapClient kakaoMapClient;

    @MockitoBean
    FuelPriceClient fuelPriceClient;

    MockHttpSession host;
    MockHttpSession minji;

    @BeforeEach
    void setUp() throws Exception {
        host = TestLogin.as(mvc, "재현");
        minji = TestLogin.as(mvc, "민지");
        when(kakaoMapClient.ready()).thenReturn(true);
        when(kakaoMapClient.find(anyString())).thenReturn(Optional.of(new KakaoMapClient.Point(127.0, 37.5)));
        var drive = new KakaoMapClient.Drive(100_000, 7_800, 5_000);
        when(kakaoMapClient.drive(any(), any())).thenReturn(Optional.of(drive));
        when(fuelPriceClient.gasoline()).thenReturn(new FuelPriceClient.Price(1_700, "어림값"));
    }

    private void survey(int memberId, MockHttpSession session, boolean hasCar, String departure) throws Exception {
        var body = """
                { "activity": "BOTH", "planning": "OUTLINE", "hasCar": %s, "separateDeparture": false,
                  "departure": %s, "mobilityLimited": false, "avoid": [] }
                """.formatted(hasCar, departure == null ? "null" : "\"" + departure + "\"");
        mvc.perform(put("/api/trips/1/members/" + memberId + "/survey").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    @Test
    void 운전하는_차의_왕복_기름값과_통행료를_사람_수로_나눈다() throws Exception {
        survey(1, host, true, "서울 마포구");
        survey(2, minji, true, "성남시 분당구");
        mvc.perform(post("/api/trips/1/roles/recommend").session(host)).andExpect(status().isOk());

        // 기름 100km / 12 * 1700 = 14,166 → 14,200(100원 올림). 차 한 대 왕복 (14,200 + 5,000) * 2 = 38,400
        // 두 대 76,800 / 8명 = 9,600. 운전한 둘을 빼면 76,800 / 6명 = 12,800
        mvc.perform(get("/api/trips/1/roles/travel").session(minji))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.legs", hasSize(2)))
                .andExpect(jsonPath("$.legs[0].driver").value(true))
                .andExpect(jsonPath("$.legs[0].km").value(100))
                .andExpect(jsonPath("$.legs[0].minutes").value(130))
                .andExpect(jsonPath("$.legs[0].fuel").value(14_200))
                .andExpect(jsonPath("$.perPerson").value(9_600))
                .andExpect(jsonPath("$.perPassenger").value(12_800))
                .andExpect(jsonPath("$.tips", hasSize(1)))
                .andExpect(jsonPath("$.tips[0]", containsString(" 차는 편도 2시간 넘게")))
                .andExpect(jsonPath("$.legs[0].departure").doesNotExist());
    }

    @Test
    void 운전이_안_정해졌으면_차마다_길만_보이고_1인_교통비는_비운다() throws Exception {
        survey(1, host, true, "서울 마포구");

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.legs", hasSize(1)))
                .andExpect(jsonPath("$.legs[0].driver").value(false))
                .andExpect(jsonPath("$.perPerson").doesNotExist())
                .andExpect(jsonPath("$.tips[0]", containsString("운전할 사람")));
    }

    @Test
    void 운전자가_출발_동네를_안_적었으면_동네를_알려_달라고_한다() throws Exception {
        survey(1, host, true, "");
        survey(2, minji, false, "");
        mvc.perform(post("/api/trips/1/roles/recommend").session(host)).andExpect(status().isOk());

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(jsonPath("$.legs[0].driver").value(true))
                .andExpect(jsonPath("$.tips[0]", containsString("출발 동네")));
    }

    // 오피넷이 느려도 길 찾기가 그 뒤에 줄 서지 않는다
    @Test
    void 기름값을_기다리는_동안_길을_찾는다() throws Exception {
        survey(1, host, true, "서울 마포구");
        var driveAsked = new CountDownLatch(1);
        when(kakaoMapClient.drive(any(), any())).thenAnswer(call -> {
            driveAsked.countDown();
            return Optional.of(new KakaoMapClient.Drive(100_000, 7_800, 5_000));
        });
        when(fuelPriceClient.gasoline()).thenAnswer(call -> {
            var askedFirst = driveAsked.await(5, TimeUnit.SECONDS);
            return new FuelPriceClient.Price(1_700, askedFirst ? "길 먼저" : "기름값 먼저");
        });

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(jsonPath("$.fuelSource").value("길 먼저"))
                .andExpect(jsonPath("$.legs[0].km").value(100));
    }

    @Test
    void 출발_동네가_없으면_그_차만_까닭을_적는다() throws Exception {
        survey(1, host, true, null);

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.legs[0].km").doesNotExist())
                .andExpect(jsonPath("$.legs[0].note", containsString("출발 동네")));
    }

    @Test
    void 차를_가져가는_사람이_없으면_안내만_준다() throws Exception {
        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message", containsString("차를 가져가는 사람")))
                .andExpect(jsonPath("$.legs", hasSize(0)));
    }

    @Test
    void 키가_없으면_안내만_준다() throws Exception {
        when(kakaoMapClient.ready()).thenReturn(false);
        survey(1, host, true, "서울 마포구");

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message", containsString("지금은 길을 찾을 수 없어서")));
    }

    @Test
    void 출발_동네는_본인과_방장만_보고_차가_없으면_남기지_않는다() throws Exception {
        survey(2, minji, true, "성남시 분당구");
        survey(3, TestLogin.as(mvc, "도윤"), false, "서울 강서구");

        mvc.perform(get("/api/trips/1/members/2/survey").session(minji))
                .andExpect(jsonPath("$.departure").value("성남시 분당구"));
        mvc.perform(get("/api/trips/1/members/2/survey").session(host))
                .andExpect(jsonPath("$.departure").value("성남시 분당구"));
        mvc.perform(get("/api/trips/1/members/2/survey").session(TestLogin.as(mvc, "도윤")))
                .andExpect(jsonPath("$.departure").doesNotExist());
        mvc.perform(get("/api/trips/1/members/3/survey").session(host))
                .andExpect(jsonPath("$.departure").doesNotExist());
    }

    @Test
    void 방_참여자가_아니면_못_본다() throws Exception {
        mvc.perform(get("/api/trips/999/roles/travel").session(host))
                .andExpect(status().isNotFound());
    }

    @Test
    void 지도에는_태우는_곳과_정한_숙소가_나오고_출발_동네는_안_나온다() throws Exception {
        survey(1, host, true, "서울 마포구");
        mvc.perform(post("/api/trips/1/roles/recommend").session(host)).andExpect(status().isOk());
        var station = new KakaoMapClient.Point(126.91, 37.54);
        when(kakaoMapClient.find("합정역 2번 출구")).thenReturn(Optional.of(station));
        var meet = "{ \"time\": \"08:30\", \"place\": \"합정역 2번 출구\" }";
        mvc.perform(put("/api/trips/1/meet").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"time\": \"07:00\", \"place\": \"서울역\" }")).andExpect(status().isOk());
        mvc.perform(put("/api/trips/1/cars/1/meet").session(host).contentType(MediaType.APPLICATION_JSON).content(meet))
                .andExpect(status().isOk());

        var road = new KakaoMapClient.Road(62_310, 4_210, List.of("강변북로"), List.of(station));
        when(kakaoMapClient.road(any(), any())).thenReturn(Optional.of(road));

        // 차가 있으면 방 전체가 모이는 곳은 지도에 따로 안 찍는다. 만나는 곳은 차마다 하나다
        mvc.perform(get("/api/trips/1/cars/map").session(minji))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stops", hasSize(1)))
                .andExpect(jsonPath("$.stops[0].label").value("재현 차"))
                .andExpect(jsonPath("$.stops[0].x").value(126.91))
                .andExpect(jsonPath("$.stops[0].way.km").value(62))
                .andExpect(jsonPath("$.stops[0].way.minutes").value(70))
                .andExpect(jsonPath("$.goal.x").value(127.0));
        verify(kakaoMapClient, never()).find("서울 마포구");
    }

    @Test
    void 숙소를_정하면_지도와_교통비가_모두_숙소까지로_바뀐다() throws Exception {
        survey(1, host, true, "서울 마포구");
        mvc.perform(post("/api/trips/1/roles/recommend").session(host)).andExpect(status().isOk());
        mvc.perform(get("/api/trips/1/roles/travel").session(host)).andExpect(jsonPath("$.goal").value("가평"));

        var stay = addStay();
        var spot = new KakaoMapClient.Point(127.3, 37.8);
        when(kakaoMapClient.findStay(stay.getTitle(), "가평"))
                .thenReturn(Optional.of(new KakaoMapClient.Stay("1", stay.getTitle(), "경기 가평군 북면", 127.3, 37.8)));
        mvc.perform(put("/api/trips/1/stays/chosen").session(host).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"stayId\": " + stay.getId() + " }"))
                .andExpect(status().is2xxSuccessful());

        mvc.perform(get("/api/trips/1/roles/travel").session(host))
                .andExpect(jsonPath("$.goal").value(stay.getTitle()));
        verify(kakaoMapClient).drive(any(), eq(spot));
        mvc.perform(get("/api/trips/1/cars").session(host)).andExpect(jsonPath("$.stayTitle").value(stay.getTitle()));
        mvc.perform(get("/api/trips/1/cars/map").session(host))
                .andExpect(jsonPath("$.goal.label").value(stay.getTitle()));
    }

    private Stay addStay() {
        var trip = tripRepository.findById(1L).orElseThrow();
        return stayRepository.save(new Stay(trip, null, "숲속 독채", "https://stay.example.com/1", null, null, Set.of()));
    }

    private void chooseStay(Long stayId) throws Exception {
        mvc.perform(put("/api/trips/1/stays/chosen").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"stayId\": " + stayId + " }")).andExpect(status().is2xxSuccessful());
    }

    @Test
    void 마트를_고르면_장보기_맡은_사람_차만_들르고_숙소를_바꾸면_풀린다() throws Exception {
        survey(1, host, true, "서울 마포구");
        mvc.perform(post("/api/trips/1/roles/recommend").session(host)).andExpect(status().isOk());
        chooseStay(addStay().getId());
        var station = new KakaoMapClient.Point(126.91, 37.54);
        when(kakaoMapClient.find("합정역")).thenReturn(Optional.of(station));
        mvc.perform(put("/api/trips/1/meet").session(host).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"time\": \"08:30\", \"place\": \"합정역\" }")).andExpect(status().isOk());

        // 역할이 없는 사람도 고를 수 있다
        mvc.perform(put("/api/trips/1/cars/mart").session(minji).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"name\": \"하나로마트\", \"x\": 127.51, \"y\": 37.83 }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mart.name").value("하나로마트"))
                .andExpect(jsonPath("$.mart.driverId").value(1));

        var straight = new KakaoMapClient.Road(62_310, 4_210, List.of(), List.of(station));
        var viaMart = new KakaoMapClient.Road(65_000, 4_930, List.of(), List.of(station));
        when(kakaoMapClient.road(any(), any())).thenReturn(Optional.of(straight));
        when(kakaoMapClient.roadVia(any(), eq(new KakaoMapClient.Point(127.51, 37.83)), any()))
                .thenReturn(Optional.of(viaMart));
        mvc.perform(get("/api/trips/1/cars/map").session(host))
                .andExpect(jsonPath("$.stops[0].way.km").value(65))
                .andExpect(jsonPath("$.stops[0].martMinutes").value(12));

        chooseStay(null);
        mvc.perform(get("/api/trips/1/cars").session(host)).andExpect(jsonPath("$.mart").isEmpty());
    }

    @Test
    void 우리나라_밖_좌표나_이름_없는_마트는_400() throws Exception {
        var abroad = "{ \"name\": \"마트\", \"x\": 10, \"y\": 10 }";
        var noName = "{ \"name\": \" \", \"x\": 127.5, \"y\": 37.8 }";
        for (var body : List.of(abroad, noName)) {
            mvc.perform(put("/api/trips/1/cars/mart").session(host).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void 지도에서_못_찾은_곳은_빠진다() throws Exception {
        when(kakaoMapClient.find(anyString())).thenReturn(Optional.empty());
        mvc.perform(get("/api/trips/1/cars/map").session(minji))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stops", hasSize(0)))
                .andExpect(jsonPath("$.goal").doesNotExist());
    }

    @Test
    void 방_사람이_아니면_지도를_못_본다() throws Exception {
        mvc.perform(get("/api/trips/1/cars/map")).andExpect(status().isUnauthorized());
    }
}
