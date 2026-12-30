package com.tripmate.service;

import com.tripmate.component.KakaoTalkClient;
import com.tripmate.component.ShareText;
import com.tripmate.dto.CarDto;
import com.tripmate.dto.TripDto;
import com.tripmate.entity.CourseStop;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.Stay;
import com.tripmate.entity.Trip;
import com.tripmate.repository.CourseStopRepository;
import com.tripmate.repository.NudgeRepository;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.TripRepository;
import com.tripmate.repository.VoteRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// 때맞춰 카톡 보내기. 방장이 한 번 켜 두면 아무도 안 눌러도 사람마다 자기에게 필요한 것만 간다.
//   사흘 전 저녁   할 일이 남은 사람에게만
//   전날 저녁      어디서 몇 시에, 누구 차로, 어느 숙소로, 무엇을 챙길지, 첫날 코스
//   당일 아침      모이는 시간과 장소만 짧게
//   다녀온 다음 날  보낼 돈이 남은 사람에게만
// 카카오가 서비스 이름으로는 못 보내게 해서 방장 이름으로 간다. 보낼 말이 없는 사람에게는 보내지 않는다
@Service
public class ReminderService {

    public static final int TODO_DAYS_BEFORE = 3;

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    // 이보다 일찍 모이면 아침 8시 카톡은 이미 나선 뒤다. 전날 저녁 것으로 충분하다
    private static final LocalTime TOO_EARLY = LocalTime.of(9, 0);
    private static final int MAX_ITEMS = 4;
    private static final Set<Nudge.Kind> TODO_KINDS =
            Set.of(Nudge.Kind.SURVEY, Nudge.Kind.VOTE, Nudge.Kind.DUES);
    private static final Set<Nudge.Kind> MONEY_KINDS = Set.of(Nudge.Kind.SETTLE, Nudge.Kind.SETTLE_SET);

    private final TripRepository tripRepository;
    private final NudgeRepository nudgeRepository;
    private final StayRepository stayRepository;
    private final VoteRepository voteRepository;
    private final CourseStopRepository courseStopRepository;
    private final CarService carService;
    private final ShoppingService shoppingService;
    private final SettleService settleService;
    private final KakaoTalkClient kakaoTalk;
    private final TransactionTemplate transaction;
    private final String siteUrl;

    // 한 사람에게 갈 카톡. path 는 "열어 보기"를 누르면 열리는 화면("/survey", 개요는 "")
    private record Letter(String receiverLoginId, String text, String path) {
    }

    // 한 번에 보낼 카톡들. 보내는 사람은 방장
    private record Letters(String senderLoginId, List<Letter> letters) {
    }

    // 살 것·챙길 것 한 줄. 정해진 줄과 직접 더한 줄을 한 꼴로 본다
    private record Thing(Long memberId, String label, boolean bring) {
    }

    public ReminderService(TripRepository tripRepository, NudgeRepository nudgeRepository,
                           StayRepository stayRepository, VoteRepository voteRepository,
                           CourseStopRepository courseStopRepository, CarService carService,
                           ShoppingService shoppingService, SettleService settleService, KakaoTalkClient kakaoTalk,
                           TransactionTemplate transaction, @Value("${tripmate.site-url}") String siteUrl) {
        this.tripRepository = tripRepository;
        this.nudgeRepository = nudgeRepository;
        this.stayRepository = stayRepository;
        this.voteRepository = voteRepository;
        this.courseStopRepository = courseStopRepository;
        this.carService = carService;
        this.shoppingService = shoppingService;
        this.settleService = settleService;
        this.kakaoTalk = kakaoTalk;
        this.transaction = transaction;
        this.siteUrl = siteUrl;
    }

    // 저녁 7시: 내일 떠나는 사람에게는 길 안내, 사흘 뒤 떠나는 방에는 남은 할 일
    public void sendBeforeDeparture(Long tripId, LocalDate today) {
        send(tripId, trip -> {
            var tomorrow = today.plusDays(1);
            if (trip.getMembers().stream().anyMatch(member -> tomorrow.equals(firstDay(trip, member)))) {
                return tomorrowLetters(trip, tomorrow);
            }
            var todoDay = trip.getStartDate().equals(today.plusDays(TODO_DAYS_BEFORE));
            return todoDay ? todoLetters(trip, today) : List.of();
        });
    }

    // 아침 8시: 오늘 떠나는 사람에게만
    public void sendDepartureDay(Long tripId, LocalDate today) {
        send(tripId, trip -> {
            var leaving = trip.getAppMembers().stream()
                    .filter(member -> today.equals(firstDay(trip, member))).toList();
            if (leaving.isEmpty()) return List.of();
            var cars = carService.cars(trip.getId()).cars();
            return lettersFor(leaving, "", member -> {
                if (joinsLater(trip, member)) return "오늘 합류하는 날이에요. 조심히 오세요!";
                var meetTime = meetOf(trip, cars, member).time();
                if (meetTime != null && meetTime.isBefore(TOO_EARLY)) return null;
                return "오늘 출발이에요!" + newLine(meetLine(trip, cars, member));
            });
        });
    }

    // 다녀온 다음 날 낮 11시: 보낼 돈이 남은 사람에게만
    public void sendMoneyLeft(Long tripId, LocalDate today) {
        send(tripId, trip -> {
            if (!trip.getEndDate().equals(today.minusDays(1))) return List.of();
            var transfers = settleService.board(trip.getId()).transfers();
            var receivers = withoutTold(trip, MONEY_KINDS, today);
            return lettersFor(receivers, Nudge.Kind.SETTLE.getPath(), member -> {
                var lines = transfers.stream().filter(transfer -> transfer.fromId().equals(member.getId()))
                        .map(transfer -> "%s 님에게 %,d원".formatted(transfer.toName(), transfer.amount()))
                        .collect(Collectors.joining("\n"));
                return lines.isEmpty() ? null : "잘 다녀왔어요? 보낼 돈이 남았어요.\n" + lines;
            });
        });
    }

    // 카카오 답을 기다리는 동안 DB 연결을 붙잡지 않게 글을 다 만든 뒤 보낸다
    private void send(Long tripId, Function<Trip, List<Letter>> writeLetters) {
        var toSend = transaction.execute(status -> {
            var trip = tripRepository.findWithMembersById(tripId).orElseThrow();
            var host = trip.getAppMembers().stream().filter(Member::isHost).findFirst().orElseThrow();
            var senderLoginId = host.getUser().getLoginId();
            // 서버를 다시 켜서 동의가 사라졌으면 읽을 것도 없다. 방장 화면에 "카톡 다시 켜기"가 떠 있다
            if (!host.isAutoTalk() || !kakaoTalk.isConnected(senderLoginId)) return null;
            var title = "[" + trip.getTitle() + "] ";
            // 모이는 곳·숙소·살 것은 방 사람 누구나 적는다. 거기 적힌 링크를 방장이 보낸 것처럼 싣지 않는다
            var letters = writeLetters.apply(trip).stream().map(letter -> new Letter(letter.receiverLoginId(),
                    ShareText.withoutLinks(title + letter.text()), letter.path())).toList();
            return new Letters(senderLoginId, letters);
        });
        if (toSend == null) return;
        // 카톡 한 번에 주소가 하나라 여는 화면이 같은 사람끼리 묶는다
        toSend.letters().stream().collect(Collectors.groupingBy(Letter::path)).forEach((path, letters) -> {
            var textByLoginId = letters.stream().collect(Collectors.toMap(Letter::receiverLoginId, Letter::text));
            kakaoTalk.sendAs(toSend.senderLoginId(), textByLoginId, siteUrl + "/trips/" + tripId + path);
        });
    }

    // 오늘 방장이 손으로 "내일 출발이에요"를 이미 보낸 사람은 뺀다
    private List<Letter> tomorrowLetters(Trip trip, LocalDate tomorrow) {
        var receivers = withoutTold(trip, Set.of(Nudge.Kind.TRIP_SOON), tomorrow.minusDays(1)).stream()
                .filter(member -> tomorrow.equals(firstDay(trip, member))).toList();
        var cars = carService.cars(trip.getId()).cars();
        var things = things(trip.getId());
        var stayTitle = stayRepository.findFirstByTripIdAndChosenTrue(trip.getId()).map(Stay::getTitle).orElse(null);
        var firstDayCourse = firstDayCourse(trip.getId());
        return lettersFor(receivers, "", member -> {
            var later = joinsLater(trip, member);
            return (later ? "내일 합류하는 날이에요." : "내일 출발이에요.")
                    + newLine(later ? null : meetLine(trip, cars, member))
                    + newLine(stayTitle == null ? null : "숙소: " + stayTitle)
                    + newLine(thingsLine("챙길 것", things, member, true))
                    + newLine(thingsLine("살 것", things, member, false))
                    + newLine(later ? null : firstDayCourse);
        });
    }

    // "첫날 코스: 서쪽 밥집 → 동쪽 수목원 → 하나로마트". 코스를 안 정했으면 null
    private String firstDayCourse(Long tripId) {
        var names = courseStopRepository.findByTripIdAndDayNoOrderById(tripId, 1).stream()
                .map(CourseStop::getName).toList();
        return names.isEmpty() ? null : "첫날 코스: " + String.join(" → ", names);
    }

    // 화면의 "할 일 남은 사람"(trip.js remindList) 가운데 떠나기 전에 해야 하는 셋.
    // "열어 보기"는 맨 앞에 적힌 일을 하는 화면으로 바로 간다
    private List<Letter> todoLetters(Trip trip, LocalDate today) {
        var stays = stayRepository.findByTripIdOrderById(trip.getId());
        var voting = !stays.isEmpty() && stays.stream().noneMatch(Stay::isChosen);
        var voterIds = voteRepository.findByStayTripId(trip.getId()).stream()
                .map(vote -> vote.getMember().getId()).collect(Collectors.toSet());
        var dues = settleService.board(trip.getId()).dues();
        var letters = new ArrayList<Letter>();
        for (var member : withoutTold(trip, TODO_KINDS, today)) {
            var todo = new LinkedHashMap<Nudge.Kind, String>();
            if (trip.isSurveyNeeded() && !member.isSurveyDone()) todo.put(Nudge.Kind.SURVEY, "설문 1분");
            if (voting && !voterIds.contains(member.getId())) todo.put(Nudge.Kind.VOTE, "숙소 한 표");
            if (dues != null && dues.pending() && dues.left().containsKey(member.getId())) {
                todo.put(Nudge.Kind.DUES, "회비 %,d원".formatted(dues.left().get(member.getId())));
            }
            if (todo.isEmpty()) continue;
            var firstPath = todo.keySet().iterator().next().getPath();
            letters.add(new Letter(member.getUser().getLoginId(),
                    "사흘 뒤 출발이에요. 이것만 남았어요.\n" + String.join(", ", todo.values()), firstPath));
        }
        return letters;
    }

    // 받을 사람마다 글을 쓴다. 할 말이 없는 사람(null)에게는 보내지 않는다
    private static List<Letter> lettersFor(List<Member> receivers, String path, Function<Member, String> write) {
        return receivers.stream()
                .map(member -> new Letter(member.getUser().getLoginId(), write.apply(member), path))
                .filter(letter -> letter.text() != null)
                .toList();
    }

    private List<Member> withoutTold(Trip trip, Set<Nudge.Kind> kinds, LocalDate today) {
        var since = today.atStartOfDay(KOREA).toInstant();
        var toldIds = nudgeRepository.findByTripIdAndKindInAndTalkedTrueAndCreatedAtAfter(trip.getId(), kinds, since)
                .stream().map(nudge -> nudge.getTarget().getId()).collect(Collectors.toSet());
        return trip.getAppMembers().stream().filter(member -> !toldIds.contains(member.getId())).toList();
    }

    private static LocalDate firstDay(Trip trip, Member member) {
        return member.getArriveOn() == null ? trip.getStartDate() : member.getArriveOn();
    }

    private static boolean joinsLater(Trip trip, Member member) {
        return firstDay(trip, member).isAfter(trip.getStartDate());
    }

    private static CarDto.Car carOf(List<CarDto.Car> cars, Member member) {
        return cars.stream()
                .filter(car -> car.driverId().equals(member.getId()) || car.riderIds().contains(member.getId()))
                .findFirst().orElse(null);
    }

    // 차가 있으면 내가 탄 차가 만나는 곳, 차가 없는 모임이면 방 전체가 모이는 곳.
    // 차가 있는데 기차·버스로 따로 가는 사람은 만나는 곳이 없다
    private static TripDto.Meet meetOf(Trip trip, List<CarDto.Car> cars, Member member) {
        if (cars.isEmpty()) return new TripDto.Meet(trip.getMeetTime(), trip.getMeetPlace());
        var car = carOf(cars, member);
        return car == null ? new TripDto.Meet(null, null) : new TripDto.Meet(car.meetTime(), car.meetPlace());
    }

    // "민지 차 · 오전 8시 · 수원역 4번 출구", 운전자는 "태울 사람 지우, 하준 · …". 정한 것이 없으면 빈 글
    private static String meetLine(Trip trip, List<CarDto.Car> cars, Member member) {
        var meet = meetOf(trip, cars, member);
        return Stream.of(carLabel(trip, carOf(cars, member), member), koreanTime(meet.time()), meet.place())
                .filter(Objects::nonNull)
                .collect(Collectors.joining(" · "));
    }

    private static String carLabel(Trip trip, CarDto.Car car, Member member) {
        if (car == null) return null;
        if (!car.driverId().equals(member.getId())) return car.driverName() + " 차";
        var riders = trip.getMembers().stream().filter(rider -> car.riderIds().contains(rider.getId()))
                .map(Member::getName).collect(Collectors.joining(", "));
        return riders.isEmpty() ? null : "태울 사람 " + riders;
    }

    // 화면(common.js koreanTime)과 같은 꼴: 오전 8시, 오후 2:30
    private static String koreanTime(LocalTime time) {
        if (time == null) return null;
        var pattern = time.getMinute() == 0 ? "a h시" : "a h:mm";
        return time.format(DateTimeFormatter.ofPattern(pattern, Locale.KOREAN));
    }

    // 맡은 사람이 있고 아직 안 산 줄만. 산 줄에는 쓴 돈이 적혀 있다
    private List<Thing> things(Long tripId) {
        var board = shoppingService.board(tripId);
        var items = board.items().stream().filter(item -> item.buyerId() != null && item.amount() == null)
                .map(item -> new Thing(item.buyerId(), item.label(), item.bring()));
        var extras = board.extras().stream().filter(extra -> extra.buyerId() != null && extra.amount() == null)
                .map(extra -> new Thing(extra.buyerId(), extra.label(), extra.bring()));
        return Stream.concat(items, extras).toList();
    }

    // "살 것: 삼겹살, 목살, 쌈채소, 햇반 외 3개"
    private static String thingsLine(String title, List<Thing> things, Member member, boolean bring) {
        var labels = things.stream()
                .filter(thing -> thing.memberId().equals(member.getId()) && thing.bring() == bring)
                .map(Thing::label).toList();
        if (labels.isEmpty()) return null;
        var shown = String.join(", ", labels.subList(0, Math.min(MAX_ITEMS, labels.size())));
        var rest = labels.size() - MAX_ITEMS;
        return title + ": " + shown + (rest > 0 ? " 외 " + rest + "개" : "");
    }

    private static String newLine(String line) {
        return line == null || line.isEmpty() ? "" : "\n" + line;
    }
}
