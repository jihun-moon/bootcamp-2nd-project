package com.tripmate.service;

import com.tripmate.component.KakaoMapClient;
import com.tripmate.component.KakaoMapClient.Place;
import com.tripmate.component.KakaoMapClient.Point;
import com.tripmate.dto.CarDto;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// 장은 어느 마트에서 볼까. 숙소(정하기 전에는 방 지역)까지 가는 길에 덜 돌아가는 순으로 고른다.
// 떠나는 곳의 이름은 출발 동네일 수 있어 내보내지 않고 "몇 분 더"만 알린다
@Service
public class MartService {

    private static final int MAX_MARTS = 5;
    private static final int MARTS_PER_SPOT = 2;
    // 길의 이쯤에서도 찾는다. 출발지 쪽에서 사면 짐을 오래 싣고 간다
    private static final double[] SPOTS_ON_ROAD = {0.6, 0.85};
    private static final int SECONDS_PER_MINUTE = 60;

    private final TravelService travelService;
    private final KakaoMapClient kakaoMapClient;
    private final AsyncTaskExecutor applicationTaskExecutor;

    public MartService(TravelService travelService, KakaoMapClient kakaoMapClient,
                       AsyncTaskExecutor applicationTaskExecutor) {
        this.travelService = travelService;
        this.kakaoMapClient = kakaoMapClient;
        this.applicationTaskExecutor = applicationTaskExecutor;
    }

    public CarDto.Marts marts(CarDto.MartSource source) {
        var goal = kakaoMapClient.ready() ? travelService.goal(source.region(), source.stayTitle()) : null;
        if (goal == null) return new CarDto.Marts(null, List.of());

        var to = new Point(goal.x(), goal.y());
        var nearGoal = nearbyMarts(to);
        var from = source.from() == null ? null : kakaoMapClient.find(source.from()).orElse(null);
        var straight = from == null ? null : driveMinutes(from, to);
        if (straight == null) {
            return new CarDto.Marts(goal.label(), nearGoal.stream()
                    .map(mart -> CarDto.MartOnWay.of(mart, mart.distance(), null)).toList());
        }

        // 길찾기는 마트마다 두 번이라 한꺼번에 묻는다
        var asked = withRoadside(nearGoal, from, to).stream()
                .map(mart -> CompletableFuture.supplyAsync(() -> {
                    // 길가에서 찾은 곳의 거리는 숙소가 아니라 그 길목에서 잰 것이라 보이지 않는다
                    var meters = nearGoal.contains(mart) ? mart.distance() : null;
                    return CarDto.MartOnWay.of(mart, meters, moreMinutes(from, mart, to, straight));
                }, applicationTaskExecutor))
                .toList();
        return new CarDto.Marts(goal.label(), asked.stream().map(CompletableFuture::join)
                .sorted(Comparator.comparing(CarDto.MartOnWay::moreMinutes,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(MAX_MARTS).toList());
    }

    private List<Place> nearbyMarts(Point center) {
        return kakaoMapClient.nearby("MT1", center);
    }

    // 숙소 둘레 마트에 가는 길 끝쪽 마트를 더한다. 두 번 찾은 곳은 한 번만
    private List<Place> withRoadside(List<Place> nearGoal, Point from, Point to) {
        var martById = new LinkedHashMap<String, Place>();
        nearGoal.forEach(mart -> martById.put(mart.id(), mart));
        var path = kakaoMapClient.road(from, to).map(KakaoMapClient.Road::path).orElse(List.of());
        if (path.isEmpty()) return nearGoal;
        for (var part : SPOTS_ON_ROAD) {
            var spot = path.get((int) ((path.size() - 1) * part));
            nearbyMarts(spot).stream().limit(MARTS_PER_SPOT).forEach(mart -> martById.putIfAbsent(mart.id(), mart));
        }
        return List.copyOf(martById.values());
    }

    // 들르면 길이 몇 분 늘어나나(장 보는 시간은 뺀다). 길을 못 찾으면 null
    private Integer moreMinutes(Point from, Place mart, Point to, int straight) {
        var come = driveMinutes(from, mart.point());
        var go = driveMinutes(mart.point(), to);
        return come == null || go == null ? null : Math.max(0, come + go - straight);
    }

    private Integer driveMinutes(Point from, Point to) {
        return kakaoMapClient.drive(from, to)
                .map(drive -> Math.round((float) drive.seconds() / SECONDS_PER_MINUTE)).orElse(null);
    }
}
