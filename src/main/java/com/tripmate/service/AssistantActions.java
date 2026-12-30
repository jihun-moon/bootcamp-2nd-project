package com.tripmate.service;

import com.tripmate.component.ShareText;
import com.tripmate.dto.AssistantDto.Action;
import com.tripmate.dto.CarDto;
import com.tripmate.dto.NudgeDto;
import com.tripmate.dto.RoleDto;
import com.tripmate.dto.SettleDto;
import com.tripmate.dto.ShoppingDto;
import com.tripmate.dto.StayDto;
import com.tripmate.dto.SurveyDto;
import com.tripmate.dto.TripDto;
import com.tripmate.entity.Chore;
import com.tripmate.entity.ShoppingPlan;
import com.tripmate.entity.ExpenseKind;
import com.tripmate.entity.Member;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// 방 비서가 대신 채워 주는 저장 단추. "고기 9만 6천원 내가 냈어"라고 하면 칸을 다 채운 "적기" 단추가 뜬다.
// AI 는 여기서 아무것도 저장하지 않는다. 사람이 단추를 누르면 화면이 평소 쓰던 저장 API 를 부르고,
// 방장인지 본인인지는 그 API 가 다시 확인한다. 그래서 숙소 메모 같은 글로 AI 를 꾀어도 몰래 바뀌는 것이 없다
@Service
public class AssistantActions {

    private static final String TREASURER_HOST_ONLY = "총무를 넣고 빼는 건 방장만 한다";
    private static final DateTimeFormatter KOREAN_DAY = DateTimeFormatter.ofPattern("M월 d일");
    // 설문 답을 단추에 보일 말로
    private static final Map<String, String> SURVEY_WORDS = Map.ofEntries(
            Map.entry("INDOOR", "숙소에서 쉬기"), Map.entry("BOTH", "쉬기 반 놀기 반"), Map.entry("OUTDOOR", "밖에서 놀기"),
            Map.entry("PLANNER", "계획형"), Map.entry("OUTLINE", "큰 틀만"), Map.entry("SPONTANEOUS", "즉흥"),
            Map.entry("DRIVING", "운전"), Map.entry("COOKING", "요리"), Map.entry("MONEY", "돈 관리"),
            Map.entry("SHOPPING", "장보기"), Map.entry("PHOTO", "사진"), Map.entry("MUSIC", "음악"));

    // Claude 에 보내는 도구 목록. 칸 이름은 저장 API 의 요청(XxxRequest)과 같다. 맨 앞 둘(find_stays, nearby)만 읽는 도구다
    private static final String TOOLS_FILE = "assistant-tools.json";

    private final JsonNode tools;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final TripService tripService;
    private final RoleService roleService;
    private final StayService stayService;
    private final ShoppingService shoppingService;
    private final SettleService settleService;
    private final CarService carService;
    private final StaySearchService staySearchService;

    public AssistantActions(JsonMapper jsonMapper, Validator validator, TripService tripService,
                            RoleService roleService, StayService stayService, ShoppingService shoppingService,
                            SettleService settleService, CarService carService,
                            StaySearchService staySearchService) throws IOException {
        try (var file = new ClassPathResource(TOOLS_FILE).getInputStream()) {
            this.tools = jsonMapper.readTree(file);
        }
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.tripService = tripService;
        this.roleService = roleService;
        this.stayService = stayService;
        this.shoppingService = shoppingService;
        this.settleService = settleService;
        this.carService = carService;
        this.staySearchService = staySearchService;
    }

    // 단추로 만들 수 없는 부탁. 까닭은 AI 가 읽고 사람에게 풀어 말한다
    public static class NotPossible extends RuntimeException {
        public NotPossible(String reason) {
            super(reason);
        }
    }

    public JsonNode tools() {
        return tools;
    }

    // 여기 없는 이름이면 null
    public Action prepare(String name, JsonNode input, Long tripId, Member me) {
        try {
            return switch (name) {
                case "add_expense" -> expense(read(input, SettleDto.ExpenseRequest.class), tripId, me);
                case "remove_expense" -> removeExpense(input.path("expenseId").asLong(), tripId, me);
                case "undo_payment" -> undoPayment(input.path("paymentId").asLong(), tripId, me);
                case "set_meet" -> meet(read(input, TripDto.Meet.class), tripId, me);
                case "set_dues" -> dues(read(input, SettleDto.DuesRequest.class), tripId, me);
                case "claim_shopping" -> claim(input, tripId, me);
                case "release_shopping" -> releaseShopping(input, tripId, me);
                case "remove_shopping" -> removeShopping(input, tripId, me);
                case "restore_shopping" -> restoreShopping(input, tripId);
                case "set_shopping_plan" -> shoppingPlan(input);
                case "write_memo" -> writeMemo(input.path("memo").asString(""), tripId);
                case "add_shopping" -> addShopping(read(input, ShoppingDto.ExtraRequest.class));
                case "set_my_dates" -> myDates(read(input, TripDto.DatesRequest.class), me);
                case "vote_stay" -> vote(read(input, StayDto.VoteRequest.class), tripId, me);
                case "add_stay" -> addStay(read(input, StayDto.CreateRequest.class));
                case "remove_stay" -> removeStay(input.path("stayId").asLong(), tripId, me);
                case "write_stay_memo" -> stayMemo(read(input, StayDto.MemoRequest.class), tripId);
                case "stop_at_mart" -> stopAtMart(input.path("name").asString(""), tripId);
                case "skip_mart" -> skipMart(tripId);
                case "fill_survey" -> fillSurvey(input, tripId, me);
                case "add_person" -> addPerson(read(input, TripDto.GuestRequest.class), me);
                case "rename_trip" -> renameTrip(input, tripId, me);
                case "draw_rooms" -> drawRooms(read(input, TripDto.DrawRequest.class));
                case "nudge" -> nudge(read(input, NudgeDto.SendRequest.class), tripId, me);
                case "set_role" -> setRole(input, tripId, me);
                case "remove_role" -> removeRole(input.path("roleId").asLong(), tripId, me);
                case "recommend_roles" -> recommendRoles(me);
                case "set_period" -> period(read(input, TripDto.PeriodRequest.class), me);
                case "set_days" -> days(input, tripId, me);
                case "set_drinks" -> drinks(input, tripId, me);
                case "choose_car" -> chooseCar(input, tripId, me);
                case "set_car_meet" -> carMeet(input, tripId, me);
                case "paid_dues" -> paidDues(idOrMine(input, "memberId", me), tripId, me);
                case "sent_money" -> sentMoney(input, tripId, me);
                case "set_rules" -> rules(read(input, TripDto.Rules.class), tripId, me);
                case "decide_stay" -> decideStay(read(input, StayDto.ChooseRequest.class), tripId, me);
                case "draw_duty" -> drawDuty(read(input, TripDto.DutyRequest.class));
                case "open_screen" -> openScreen(read(input, ScreenRequest.class));
                case "press_menu" -> read(input, MenuRequest.class).menu().action;
                default -> null;
            };
        } catch (JacksonException e) {
            throw new NotPossible("칸의 꼴이 맞지 않는다");
        }
    }

    // 저장 API 와 같은 규칙(@Valid)으로 미리 본다. 누르면 400 이 나는 단추를 띄우지 않게
    private <T> T read(JsonNode input, Class<T> type) {
        var request = jsonMapper.treeToValue(input, type);
        if (!validator.validate(request).isEmpty()) throw new NotPossible("금액이나 글자 수가 적을 수 있는 범위를 넘는다");
        return request;
    }

    // 남의 번호가 오면 그 사람, 안 왔으면 묻는 사람
    private static Long idOrMine(JsonNode input, String field, Member me) {
        return input.path(field).isNumber() ? input.path(field).asLong() : me.getId();
    }

    private static Long idForSelfOrHost(JsonNode input, Member me) {
        var memberId = idOrMine(input, "memberId", me);
        if (!memberId.equals(me.getId()) && !me.isHost()) throw new NotPossible("남의 것은 방장만 대신 적는다");
        return memberId;
    }

    private String nameOrMe(Long memberId, Long tripId, Member me) {
        return memberId.equals(me.getId()) ? "나" : names(tripId, me, List.of(memberId)) + " 님";
    }

    private Action expense(SettleDto.ExpenseRequest request, Long tripId, Member me) {
        var payerId = Objects.requireNonNullElse(request.payerId(), me.getId());
        if (!payerId.equals(me.getId()) && !settleService.board(tripId).recorderIds().contains(me.getId())) {
            throw new NotPossible("남이 낸 돈은 방장이나 총무만 적는다. 낸 사람이 직접 적으면 된다");
        }
        var memo = request.memo() == null ? "" : " · " + request.memo();
        var detail = request.kind().getLabel() + memo + " · " + moneyNames(tripId, me, List.of(payerId)) + " 님이 냄";
        if (request.sharerIds() != null && !request.sharerIds().isEmpty()) {
            detail += " · " + moneyNames(tripId, me, request.sharerIds()) + "만 나눔";
        }
        var spentOn = request.spentOn() == null ? spentToday(request.kind(), tripId, me) : request.spentOn();
        if (spentOn != null) detail += " · " + KOREAN_DAY.format(spentOn);
        if (request.detail() != null) detail += "\n" + request.detail();
        return new Action("쓴 돈 " + won(request.amount()), detail, "저장", "POST", "/expenses",
                new SettleDto.ExpenseRequest(request.kind(), request.memo(), request.amount(), request.sharerIds(),
                        request.payerId(), spentOn, null, request.detail()));
    }

    // 여행 중에 적는 돈은 오늘 쓴 돈이다. 날짜를 비우면 아직 안 온 사람에게도 나뉜다. 숙소비는 늘 모두 나눈다
    private LocalDate spentToday(ExpenseKind kind, Long tripId, Member me) {
        var trip = tripService.find(tripId, me);
        var today = LocalDate.now();
        if (kind == ExpenseKind.STAY || trip.startDate() == null) return null;
        return today.isBefore(trip.startDate()) || today.isAfter(trip.endDate()) ? null : today;
    }

    private Action removeExpense(Long expenseId, Long tripId, Member me) {
        var board = settleService.board(tripId);
        var line = board.lines().stream().filter(each -> !each.shopping() && expenseId.equals(each.id())).findFirst()
                .orElseThrow(() -> new NotPossible("정산에 없는 줄이다. 장보기에서 온 돈은 메모 화면에서 고친다"));
        if (!line.payerId().equals(me.getId()) && !board.recorderIds().contains(me.getId())) {
            throw new NotPossible("낸 사람이나 방장·총무만 지운다");
        }
        return new Action("쓴 돈 " + won(line.amount()) + " 삭제", line.label() + " · " + line.payerName() + " 님이 냄",
                "삭제", "DELETE", "/expenses/" + expenseId, null);
    }

    // 회비 줄은 회비 화면의 "냈어요 취소"와 같은 길로 푼다
    private Action undoPayment(Long paymentId, Long tripId, Member me) {
        var paid = settleService.board(tripId).payments().stream().filter(each -> each.id().equals(paymentId))
                .findFirst().orElseThrow(() -> new NotPossible("보냈다고 적은 줄에 없다"));
        if (!me.isHost() && !List.of(paid.fromId(), paid.toId()).contains(me.getId())) {
            throw new NotPossible("보낸 사람, 받은 사람, 방장만 되돌린다");
        }
        var path = paid.dues() ? "/dues/paid/" + paid.fromId() : "/payments/" + paymentId;
        var detail = paid.fromName() + " 님이 " + paid.toName() + " 님께 " + won(paid.amount());
        return new Action(paid.dues() ? "회비 냈어요 취소" : "보냈어요 취소", detail, "취소", "DELETE", path, null);
    }

    // 저장은 두 칸을 통째로 바꾸므로, 말하지 않은 칸은 지금 값을 그대로 넣는다
    private Action meet(TripDto.Meet request, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("모이는 시간·장소는 방장만 정한다");
        if (!carService.cars(tripId).cars().isEmpty()) {
            throw new NotPossible("차가 있는 방은 만나는 곳이 차마다 있다. set_car_meet 로 그 차에 정하라");
        }
        var now = tripService.find(tripId, me).meet();
        var time = request.time() == null ? now.time() : request.time();
        var place = request.place() == null ? now.place() : request.place();
        if (time == null && place == null) throw new NotPossible("시간이나 장소 가운데 하나는 있어야 한다");
        var detail = Stream.of(time, place).filter(Objects::nonNull).map(Object::toString)
                .collect(Collectors.joining(" · "));
        return new Action("모이는 곳", detail, "정하기", "PUT", "/meet", new TripDto.Meet(time, place));
    }

    private Action dues(SettleDto.DuesRequest request, Long tripId, Member me) {
        if (!settleService.board(tripId).recorderIds().contains(me.getId())) {
            throw new NotPossible("회비는 방장이나 총무만 정한다");
        }
        var collector = names(tripId, me, List.of(request.collectorId()));
        return new Action("회비 1인 " + won(request.amount()), collector + " 님에게 모아요", "정하기", "PUT", "/dues", request);
    }

    private Action claim(JsonNode input, Long tripId, Member me) {
        var request = read(input, ShoppingDto.ClaimRequest.class);
        var line = shoppingLine(input, tripId);
        if (line.buyerId() != null && !line.buyerId().equals(me.getId())) {
            throw new NotPossible(line.buyerName() + " 님이 이미 챙기기로 했다");
        }
        if (!line.bring() && line.buyerId() == null) {
            throw new NotPossible("장은 다 같이 봐서 살 것은 맡는 사람이 없다. 이미 샀으면 add_expense 로 쓴 돈을 적는다");
        }
        if (request.amount() == null) return new Action(line.what(), "내가 챙겨요", "내가 할게", "PUT", line.path(), request);
        return new Action(line.what(), "쓴 돈 " + won(request.amount()), "저장", "PUT", line.path(), request);
    }

    private Action releaseShopping(JsonNode input, Long tripId, Member me) {
        var line = shoppingLine(input, tripId);
        if (line.buyerId() == null) throw new NotPossible("아무도 안 맡은 줄이다");
        if (!line.buyerId().equals(me.getId()) && !me.isHost()) throw new NotPossible("맡은 사람이나 방장만 내려놓는다");
        var path = line.addedById() == null ? line.path() : line.path() + "/claim";
        return new Action(line.what(), line.buyerName() + " 님이 맡은 걸 취소해요", "취소", "DELETE", path, null);
    }

    private Action removeShopping(JsonNode input, Long tripId, Member me) {
        var line = shoppingLine(input, tripId);
        if (line.buyerId() != null) throw new NotPossible("누가 맡은 건 못 뺀다. 먼저 내려놓아야 한다");
        if (line.addedById() == null) {
            return new Action(line.what(), "목록에서 삭제해요", "삭제", "PUT", "/shopping/removed/" + line.key(), null);
        }
        if (!line.addedById().equals(me.getId()) && !me.isHost()) throw new NotPossible("더한 사람이나 방장만 뺀다");
        return new Action(line.what(), "목록에서 삭제해요", "삭제", "DELETE", line.path(), null);
    }

    private Action restoreShopping(JsonNode input, Long tripId) {
        var key = input.path("item").asString();
        var item = shoppingService.board(tripId).removed().stream().filter(each -> each.key().name().equals(key))
                .findFirst().orElseThrow(() -> new NotPossible("뺀 것에 없는 줄이다"));
        return new Action(item.label(), "삭제한 것을 다시 목록에 추가해요", "다시 추가", "DELETE", "/shopping/removed/" + key, null);
    }

    // 정해진 줄(items)과 직접 더한 줄(extras)을 같은 꼴로. 정해진 줄은 더한 사람(addedById)이 없다
    private record ShoppingLine(String key, String path, String label, String quantity, boolean bring,
            Long buyerId, String buyerName, Long addedById) {

        String what() {
            return quantity == null ? label : label + " " + quantity;
        }
    }

    private ShoppingLine shoppingLine(JsonNode input, Long tripId) {
        var key = input.path("item").asString();
        var board = shoppingService.board(tripId);
        var items = board.items().stream().map(item -> new ShoppingLine(item.key().name(),
                "/shopping/items/" + item.key(), item.label(), item.quantity(), item.bring(),
                item.buyerId(), item.buyerName(), null));
        var extras = board.extras().stream().map(extra -> new ShoppingLine(extra.id().toString(),
                "/shopping/extras/" + extra.id(), extra.label(), extra.quantity(), extra.bring(),
                extra.buyerId(), extra.buyerName(), extra.addedById()));
        return Stream.concat(items, extras).filter(line -> line.key().equals(key)).findFirst()
                .orElseThrow(() -> new NotPossible("살 것·챙겨 갈 것에 없는 줄이다"));
    }

    // 지금 적힌 글을 before 로 같이 보낸다. 단추를 누르기 전에 친구가 메모를 고쳤으면 덮어쓰지 않고 409 가 난다
    private Action writeMemo(String memo, Long tripId) {
        var before = shoppingService.board(tripId).memo();
        var request = new ShoppingDto.MemoRequest(memo.strip(), before);
        if (request.memo().isEmpty()) throw new NotPossible("메모에 적을 글이 없다");
        if (!validator.validate(request).isEmpty()) throw new NotPossible("메모는 " + ShoppingPlan.MAX_MEMO + "자까지다");
        return new Action("우리 메모", request.memo(), "저장", "PUT", "/shopping/memo", request);
    }

    private Action shoppingPlan(JsonNode input) {
        var request = read(input, ShoppingDto.PlanRequest.class);
        var parts = new ArrayList<String>();
        if (request.bbqMeals() != null) parts.add("고기 굽기 " + request.bbqMeals() + "번");
        if (request.breakfasts() != null) parts.add("아침 해 먹기 " + request.breakfasts() + "번");
        if (request.meatGrams() != null) parts.add("1인 고기 " + request.meatGrams() + "g");
        if (request.drinkers() != null) parts.add("술 마시는 사람 " + request.drinkers() + "명");
        if (request.drinkLevel() != null) parts.add("술 양 " + request.drinkLevel().getLabel());
        if (parts.isEmpty()) throw new NotPossible("고기를 몇 번 구울지나 고기 양, 술 양을 말해야 한다");
        return new Action("살 양", String.join(" · ", parts), "정하기", "PUT", "/shopping/plan", request);
    }

    private Action addShopping(ShoppingDto.ExtraRequest request) {
        var what = request.quantity() == null ? request.label() : request.label() + " " + request.quantity();
        if (!request.bring()) {
            var line = new ShoppingDto.MemoLineRequest(what);
            return new Action(what, "우리 메모에 추가해요", "추가", "POST", "/shopping/memo/lines", line);
        }
        var detail = "챙겨 갈 것에 추가해요" + (Boolean.TRUE.equals(request.mine()) ? " · 내가 챙겨요" : "");
        return new Action(what, detail, "추가", "POST", "/shopping/extras", request);
    }

    private Action myDates(TripDto.DatesRequest request, Member me) {
        var days = request.dates().stream().sorted().toList();
        if (days.isEmpty() || days.get(0).isBefore(LocalDate.now())) throw new NotPossible("오늘부터 뒤의 날짜만 고를 수 있다");
        var detail = days.stream().map(KOREAN_DAY::format).collect(Collectors.joining(", "));
        return new Action("내가 되는 날", detail, "저장", "PUT", "/members/" + me.getId() + "/dates", request);
    }

    private Action vote(StayDto.VoteRequest request, Long tripId, Member me) {
        if (request.stayId() == null) {
            return new Action("숙소 표", "내 표를 취소해요", "취소", "PUT", "/votes/" + me.getId(), request);
        }
        var title = stayTitle(tripId, request.stayId());
        return new Action(title, "내 표를 여기에 넣어요", "투표하기", "PUT", "/votes/" + me.getId(), request);
    }

    private Action decideStay(StayDto.ChooseRequest request, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("숙소를 마지막으로 정하는 건 방장만 한다");
        if (request.stayId() == null) {
            return new Action("정한 숙소 풀기", "다시 투표할 수 있어요", "취소", "PUT", "/stays/chosen", request);
        }
        var title = stayTitle(tripId, request.stayId());
        return new Action(title, "우리 숙소로 정해요", "정하기", "PUT", "/stays/chosen", request);
    }

    private String stayTitle(Long tripId, Long stayId) {
        return findStay(tripId, stayId).title();
    }

    private StayDto.StayView findStay(Long tripId, Long stayId) {
        return stayService.board(tripId).stays().stream().filter(stay -> stay.id().equals(stayId)).findFirst()
                .orElseThrow(() -> new NotPossible("숙소 후보에 없다"));
    }

    // 이름은 AI 가 적은 것이라 다른 사이트로 가는 링크여도 그럴듯해 보인다. 어디로 가는 링크인지 같이 보인다
    private Action addStay(StayDto.CreateRequest request) {
        var title = Objects.requireNonNullElse(request.title(), "숙소 링크");
        var price = request.price() == null ? "" : won(request.price()) + " · ";
        var site = Objects.requireNonNullElse(StayService.hostOf(ShareText.of(request.url()).url()), "알 수 없는");
        var detail = price + site + " 링크를 후보에 추가해요";
        return new Action(title, detail, "추가", "POST", "/stays", request);
    }

    private Action removeStay(Long stayId, Long tripId, Member me) {
        var stay = findStay(tripId, stayId);
        if (!me.getId().equals(stay.addedById()) && !me.isHost()) throw new NotPossible("올린 사람이나 방장만 뺀다");
        return new Action(stay.title(), "후보에서 삭제해요. 받은 표도 같이 지워져요", "삭제", "DELETE", "/stays/" + stayId, null);
    }

    // 전에 적은 메모는 AI 에게 보이지 않으므로 덮지 않고 뒤에 붙인다
    private Action stayMemo(StayDto.MemoRequest request, Long tripId) {
        var stay = stayService.board(tripId).stays().stream().filter(StayDto.StayView::chosen).findFirst()
                .orElseThrow(() -> new NotPossible("숙소를 아직 안 정했다. 정한 숙소에만 적는다"));
        // 뒤에 붙이는 것은 저장할 때 서버가 한다. 단추를 띄운 뒤 친구가 적은 메모까지 남는다
        return new Action("숙소 메모", request.memo(), "저장", "PUT", "/stays/" + stay.id() + "/memo",
                new StayDto.MemoRequest(request.memo(), true));
    }

    // 좌표는 AI 에게 묻지 않고 카카오맵이 찾은 가까운 마트에서 이름으로 고른다
    private Action stopAtMart(String name, Long tripId) {
        if (carService.cars(tripId).cars().isEmpty()) throw new NotPossible("운전하는 사람이 아직 없다");
        var marts = nearbyMarts(tripId);
        var mart = marts.stream().filter(each -> each.name().contains(name.strip())).findFirst()
                .orElseThrow(() -> new NotPossible(marts.isEmpty() ? "숙소를 안 정했거나 가까운 마트를 못 찾았다"
                        : "그 마트는 숙소 가까이에 없다. nearby 로 이름을 확인하라"));
        return new Action(mart.name(), "가는 길에 들러요", "들르기", "PUT", "/cars/mart",
                new CarDto.MartRequest(mart.name(), mart.x(), mart.y()));
    }

    private List<StayDto.PlaceView> nearbyMarts(Long tripId) {
        try {
            return staySearchService.nearby(tripId, StayDto.NearbyKind.MART).places();
        } catch (ResponseStatusException e) {
            throw new NotPossible(e.getReason());
        }
    }

    private Action skipMart(Long tripId) {
        var mart = carService.cars(tripId).mart();
        if (mart == null) throw new NotPossible("들르기로 한 마트가 없다");
        return new Action(mart.name(), "들르지 않고 바로 가요", "취소", "DELETE", "/cars/mart", null);
    }

    // 이미 낸 설문을 이걸로 덮으면 출발 동네와 이동 제약이 지워진다. 처음 내는 사람에게만 띄운다
    // 이동 제약과 출발 동네는 AI 가 다루지 않는다. 있으면 설문 화면에서 본인이 고친다
    private Action fillSurvey(JsonNode input, Long tripId, Member me) {
        var done = tripService.find(tripId, me).members().stream()
                .anyMatch(member -> member.id().equals(me.getId()) && member.surveyDone());
        if (done) throw new NotPossible("이미 설문을 했다. 고치려면 open_screen SURVEY");
        var answer = jsonMapper.createObjectNode().setAll((ObjectNode) input);
        var request = read(answer.put("separateDeparture", input.path("separateDeparture").asBoolean(false))
                .put("mobilityLimited", false).putNull("departure"), SurveyDto.Request.class);
        var detail = Stream.of(SURVEY_WORDS.get(request.activity().name()), SURVEY_WORDS.get(request.planning().name()),
                        rideText(request), choreText(request.want(), " 하고 싶어요"),
                        choreText(request.avoid(), "만 빼 줘요"), request.wish())
                .filter(Objects::nonNull).collect(Collectors.joining(" · "));
        return new Action("내 설문", detail, "저장", "PUT", "/members/" + me.getId() + "/survey", request);
    }

    private static String rideText(SurveyDto.Request request) {
        if (request.hasCar()) return "차 있어요";
        return request.separateDeparture() ? "기차·버스로 따로 가요" : "차 없어요";
    }

    private static String choreText(Set<Chore> chores, String ending) {
        if (chores == null || chores.isEmpty()) return null;
        return chores.stream().map(chore -> SURVEY_WORDS.get(chore.name())).sorted()
                .collect(Collectors.joining(", ")) + ending;
    }

    private Action addPerson(TripDto.GuestRequest request, Member me) {
        if (!me.isHost()) throw new NotPossible("이름만 넣기는 방장만 한다");
        return new Action(request.name(), "이름만 넣고 1인 금액에 같이 세요", "추가", "POST", "/members", request);
    }

    private Action renameTrip(JsonNode input, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("방 이름과 지역은 방장만 고친다");
        var now = tripService.find(tripId, me);
        var trip = jsonMapper.createObjectNode().put("title", input.path("title").asString(now.title()))
                .put("destination", input.path("destination").asString(now.destination()));
        var request = read(trip, TripDto.RenameRequest.class);
        var detail = request.destination() == null ? "지역 없음" : request.destination();
        return new Action(request.title(), detail, "수정", "PUT", "", request);
    }

    private Action drawRooms(TripDto.DrawRequest request) {
        return new Action("방 " + request.rooms() + "개", "누가 어느 방인지 뽑아요", "뽑기", "POST", "/room-draw", request);
    }

    // 저장은 세 칸을 통째로 바꾸므로, 말하지 않은 칸은 지금 값을 그대로 넣는다
    private Action rules(TripDto.Rules request, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("돈 규칙은 방장만 정한다");
        var now = tripService.find(tripId, me).rules();
        var fuel = request.driverPaysFuel() == null ? now.driverPaysFuel() : request.driverPaysFuel();
        var refund = request.refundNoShow() == null ? now.refundNoShow() : request.refundNoShow();
        var drinks = request.drinksSeparate() == null ? now.drinksSeparate() : request.drinksSeparate();
        var detail = Stream.of(ruleText(fuel, "운전한 사람도 기름값 같이", "운전한 사람은 기름값 빼 줘요"),
                        ruleText(refund, "전날 빠지면 예약금 돌려줘요", "전날 빠지면 예약금 안 돌려줘요"),
                        ruleText(drinks, "술값은 마신 사람만", "술값은 다 같이"))
                .filter(Objects::nonNull).collect(Collectors.joining(" · "));
        if (detail.isEmpty()) throw new NotPossible("셋 가운데 하나는 있어야 한다");
        return new Action("돈 규칙", detail, "정하기", "PUT", "/rules", new TripDto.Rules(fuel, refund, drinks));
    }

    private static String ruleText(Boolean value, String yes, String no) {
        if (value == null) return null;
        return value ? yes : no;
    }

    private Action drawDuty(TripDto.DutyRequest request) {
        return new Action(request.duty() + " 당번", "한 명을 뽑아요", "뽑기", "POST", "/duty-draw", request);
    }

    private Action nudge(NudgeDto.SendRequest request, Long tripId, Member me) {
        if (request.kind().isNews()) throw new NotPossible("할 일만 찌를 수 있다. 정해진 것은 그 화면에서 알린다");
        var detail = request.kind().getLabel() + " 하라고 알려요";
        // 카톡 글은 AI 가 쓰지 않는다. 누구에게 무슨 일인지만 넘긴다
        var nudge = new NudgeDto.SendRequest(request.memberIds(), request.kind());
        return new Action(names(tripId, me, request.memberIds()) + " 님", detail, "콕 찌르기", "POST", "/nudges", nudge);
    }

    // 그 사이 누가 내 카드를 옮겼으면 저장 API 가 409 를 주도록 지금 본 version 을 같이 넣는다
    private Action setRole(JsonNode input, Long tripId, Member me) {
        roleService.requireHostAfterTrip(tripId, me);
        var memberId = idOrMine(input, "memberId", me);
        var name = nameOrMe(memberId, tripId, me);
        var board = roleService.board(tripId);
        var assignment = board.assignments().stream().filter(each -> each.memberId().equals(memberId)).findFirst();
        var version = assignment.map(RoleDto.AssignmentView::version).orElse(null);
        var isTreasurer = assignment.isPresent()
                && roleOf(board, assignment.get().roleId()).hostOnly();
        if (isTreasurer && !me.isHost()) throw new NotPossible(TREASURER_HOST_ONLY);
        var path = "/roles/assignments/" + memberId;
        if (!input.path("roleId").isNumber()) {
            if (version == null) throw new NotPossible("맡은 역할이 없다");
            return new Action(name, "맡은 역할에서 빼요", "삭제", "PATCH", path, new RoleDto.MoveRequest(null, version));
        }
        var role = roleOf(board, input.path("roleId").asLong());
        if (role.hostOnly() && !me.isHost()) throw new NotPossible(TREASURER_HOST_ONLY);
        return new Action(role.title(), name.equals("나") ? "내가 맡아요" : name + "이 맡아요", "맡기기", "PATCH", path,
                new RoleDto.MoveRequest(role.id(), version));
    }

    private Action removeRole(Long roleId, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("역할 칸을 지우는 건 방장만 한다");
        var role = roleOf(roleService.board(tripId), roleId);
        return new Action(role.title() + " 역할", "역할 칸을 삭제해요. 맡은 사람은 역할이 없어져요", "삭제", "DELETE",
                "/roles/" + role.id(), null);
    }

    private static RoleDto.RoleView roleOf(RoleDto.Board board, Long roleId) {
        return board.roles().stream().filter(each -> each.id().equals(roleId)).findFirst()
                .orElseThrow(() -> new NotPossible("역할 목록에 없다"));
    }

    private Action recommendRoles(Member me) {
        if (!me.isHost()) throw new NotPossible("역할을 한꺼번에 나누는 건 방장만 한다. 한 사람 자리는 역할 탭에서 누구나 옮긴다");
        return new Action("역할 다시 나누기", "지금 자리를 지우고 설문 답대로 나눠요", "다시 추천받기", "POST", "/roles/recommend", null);
    }

    private Action period(TripDto.PeriodRequest request, Member me) {
        if (!me.isHost()) throw new NotPossible("여행 날짜는 방장만 정한다");
        if (request.endDate().isBefore(request.startDate()) || request.endDate().isBefore(LocalDate.now())) {
            throw new NotPossible("지난 날짜이거나 끝이 시작보다 앞이다");
        }
        var detail = KOREAN_DAY.format(request.startDate()) + " ~ " + KOREAN_DAY.format(request.endDate());
        return new Action("여행 날짜", detail, "정하기", "PUT", "/period", request);
    }

    private Action days(JsonNode input, Long tripId, Member me) {
        var request = read(input, TripDto.DaysRequest.class);
        var memberId = idForSelfOrHost(input, me);
        var trip = tripService.find(tripId, me);
        if (trip.startDate() == null) throw new NotPossible("여행 날짜가 아직 없다");
        var now = trip.members().stream().filter(member -> member.id().equals(memberId)).findFirst()
                .orElseThrow(() -> new NotPossible("이 방에 없는 사람이다"));
        var arrive = request.arriveOn() == null ? now.arriveOn() : request.arriveOn();
        var leave = request.leaveOn() == null ? now.leaveOn() : request.leaveOn();
        var first = Objects.requireNonNullElse(arrive, trip.startDate());
        var last = Objects.requireNonNullElse(leave, trip.endDate());
        if (first.isBefore(trip.startDate()) || last.isAfter(trip.endDate()) || last.isBefore(first)) {
            throw new NotPossible("여행 날짜(" + trip.startDate() + " ~ " + trip.endDate() + ") 안이 아니다");
        }
        var detail = KOREAN_DAY.format(first) + "에 와서 " + KOREAN_DAY.format(last) + "에 가요";
        return new Action(nameOrMe(memberId, tripId, me) + " 있는 날", detail, "저장", "PUT",
                "/members/" + memberId + "/days",
                new TripDto.DaysRequest(arrive, leave));
    }

    private Action drinks(JsonNode input, Long tripId, Member me) {
        var request = read(input, TripDto.DrinksRequest.class);
        var memberId = idForSelfOrHost(input, me);
        var detail = request.drinks() ? "술 마셔요" : "술 안 마셔요";
        return new Action(nameOrMe(memberId, tripId, me), detail, "저장", "PUT",
                "/members/" + memberId + "/drinks", request);
    }

    private Action chooseCar(JsonNode input, Long tripId, Member me) {
        var request = read(input, CarDto.RideRequest.class);
        var memberId = idForSelfOrHost(input, me);
        var name = nameOrMe(memberId, tripId, me);
        var cars = carService.cars(tripId).cars();
        if (cars.stream().anyMatch(car -> car.driverId().equals(memberId))) {
            throw new NotPossible("그 사람은 운전자라 자기 차에 탄다");
        }
        var path = "/cars/rides/" + memberId;
        if (request.driverId() == null) {
            return new Action(name + " 따로 가기", "기름값 나누기에서 빠져요", "정하기", "PUT", path, request);
        }
        var car = cars.stream().filter(each -> each.driverId().equals(request.driverId())).findFirst()
                .orElseThrow(() -> new NotPossible("운전하는 사람의 차만 고를 수 있다"));
        return new Action(car.driverName() + " 차", name + " · 이 차에 타고 기름값을 같이 나눠요", "타기", "PUT", path, request);
    }

    // 저장은 두 칸을 통째로 바꾸므로, 말하지 않은 칸은 지금 값을 그대로 넣는다
    private Action carMeet(JsonNode input, Long tripId, Member me) {
        var request = read(input, CarDto.MeetRequest.class);
        var driverId = input.path("driverId").asLong();
        if (!me.getId().equals(driverId) && !me.isHost()) throw new NotPossible("그 차 운전자나 방장만 정한다");
        var car = carService.cars(tripId).cars().stream().filter(each -> each.driverId().equals(driverId)).findFirst()
                .orElseThrow(() -> new NotPossible("운전하는 사람의 차만 정할 수 있다"));
        var time = request.time() == null ? car.meetTime() : request.time();
        var place = request.place() == null ? car.meetPlace() : request.place();
        var detail = Stream.of(time, place).filter(Objects::nonNull).map(Object::toString)
                .collect(Collectors.joining(" · "));
        return new Action(car.driverName() + " 차 타는 곳", detail, "정하기", "PUT", "/cars/" + driverId + "/meet",
                new CarDto.MeetRequest(time, place));
    }

    private Action paidDues(Long memberId, Long tripId, Member me) {
        var dues = settleService.board(tripId).dues();
        if (dues == null) throw new NotPossible("걷는 회비가 없다");
        if (dues.collectorId().equals(memberId)) throw new NotPossible("그 사람이 회비를 걷는 총무다");
        if (dues.paidIds().contains(memberId)) throw new NotPossible("이미 냈다고 적혀 있다");
        if (!me.isHost() && !List.of(memberId, dues.collectorId()).contains(me.getId())) {
            throw new NotPossible("남의 회비는 방장이나 총무만 적는다");
        }
        var detail = nameOrMe(memberId, tripId, me) + " → " + dues.collectorName() + " 님";
        return new Action("회비 " + won(dues.left().get(memberId)), detail, "냈어요", "PUT", "/dues/paid/" + memberId, null);
    }

    // 금액을 AI 에게 묻지 않는다. 정산 표의 줄을 그대로 쓴다
    private Action sentMoney(JsonNode input, Long tripId, Member me) {
        var fromId = idOrMine(input, "fromId", me);
        var toId = input.path("toId").asLong();
        if (!me.isHost() && !List.of(fromId, toId).contains(me.getId())) {
            throw new NotPossible("보낸 사람, 받은 사람, 방장만 적는다");
        }
        var board = settleService.board(tripId);
        var transfer = board.transfers().stream()
                .filter(each -> each.fromId().equals(fromId) && each.toId().equals(toId)).findFirst()
                .orElseThrow(() -> new NotPossible("정산에 그 두 사람 사이 보낼 돈이 없다"));
        var from = fromId.equals(me.getId()) ? "나" : transfer.fromName() + " 님";
        var detail = from + " · 보냈다고 적어요";
        return new Action(transfer.toName() + " 님께 " + won(transfer.amount()), detail, "보냈어요", "POST",
                "/payments", new SettleDto.PaymentRequest(fromId, toId, transfer.amount(),
                board.payments().stream().mapToLong(SettleDto.Paid::id).max().orElse(0)));
    }

    private enum Screen {
        OVERVIEW("개요", ""), SURVEY("설문", "/survey"), ROLES("역할", "/roles"), STAYS("숙소", "/stays"),
        SHOPPING("메모", "/shopping"), RECEIPT("정산", "/receipt");

        private final String label;
        private final String path;

        Screen(String label, String path) {
            this.label = label;
            this.path = path;
        }
    }

    private record ScreenRequest(@NotNull Screen screen, @NotBlank @Size(max = 40) String todo) {
    }

    // method 가 GET 이면 화면은 저장하지 않고 /trips/{이 방} 뒤에 path 를 붙인 화면을 연다
    private Action openScreen(ScreenRequest request) {
        var screen = request.screen();
        return new Action(request.todo(), screen.label + " 화면에서 해요", "열기", "GET", screen.path, null);
    }

    // method 가 CLICK 이면 화면이 path 의 단추(이름 메뉴, common.html)를 대신 누른다. 나가기·초대는 그 단추가 하던 대로 한 번 더 묻는다
    private enum Menu {
        INVITE("친구 초대하기", "초대 링크를 카톡으로 보내요", "초대", "#btn-share-invite"),
        BIG_TEXT("글씨 크기 바꾸기", "이 기기에서만 바뀌어요", "바꾸기", "#btn-big-text"),
        LEAVE("방 나가기", "누르면 한 번 더 물어봐요", "나가기", "#btn-leave"),
        LOGOUT("로그아웃", "이 기기에서 나가요", "로그아웃", "#btn-logout");

        private final Action action;

        Menu(String title, String detail, String button, String path) {
            this.action = new Action(title, detail, button, "CLICK", path, null);
        }
    }

    private record MenuRequest(@NotNull Menu menu) {
    }

    // 이 방에 없는 번호가 하나라도 있으면 단추를 만들지 않는다
    private String names(Long tripId, Member me, Collection<Long> memberIds) {
        var found = tripService.find(tripId, me).members().stream()
                .filter(member -> memberIds.contains(member.id())).map(TripDto.MemberResponse::name).toList();
        if (found.size() != memberIds.size()) throw new NotPossible("이 방에 없는 사람이다");
        return String.join(", ", found);
    }

    // 쓴 돈에는 떠난 뒤에 나간 사람도 넣는다. 빼면 줄을 고칠 때 그 사람 몫이 남은 사람에게 옮겨진다
    private String moneyNames(Long tripId, Member me, Collection<Long> memberIds) {
        var members = tripService.find(tripId, me).members().stream()
                .filter(member -> memberIds.contains(member.id())).map(TripDto.MemberResponse::name);
        var left = settleService.board(tripId).leftMembers().stream()
                .filter(member -> memberIds.contains(member.id())).map(SettleDto.LeftMember::name);
        var found = Stream.concat(members, left).toList();
        if (found.size() != memberIds.size()) throw new NotPossible("이 방에 없는 사람이다");
        return String.join(", ", found);
    }

    private static String won(int amount) {
        return "%,d원".formatted(amount);
    }
}
