package com.tripmate.service;

import com.tripmate.dto.AssistantDto.Action;
import com.tripmate.dto.CarDto;
import com.tripmate.dto.NudgeDto;
import com.tripmate.dto.RoleDto;
import com.tripmate.dto.SettleDto;
import com.tripmate.dto.ShoppingDto;
import com.tripmate.dto.StayDto;
import com.tripmate.dto.TripDto;
import com.tripmate.entity.Member;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// 방 비서가 대신 채워 주는 저장 단추. "고기 9만 6천원 내가 냈어"라고 하면 칸을 다 채운 "적기" 단추가 뜬다.
// AI 는 여기서 아무것도 저장하지 않는다. 사람이 단추를 누르면 화면이 평소 쓰던 저장 API 를 부르고,
// 방장인지 본인인지는 그 API 가 다시 확인한다. 그래서 숙소 메모 같은 글로 AI 를 꾀어도 몰래 바뀌는 것이 없다
@Service
public class AssistantActions {

    private static final DateTimeFormatter KOREAN_DAY = DateTimeFormatter.ofPattern("M월 d일");

    // Claude 에 보내는 도구 목록. 칸 이름은 저장 API 의 요청(XxxRequest)과 같다
    private static final String TOOLS = """
            [
              { "name": "add_expense", "description": "먼저 낸 돈을 정산에 적는 단추. 금액을 들었을 때만",
                "input_schema": { "type": "object", "required": ["kind", "memo", "amount"], "properties": {
                  "kind": { "enum": ["STAY", "FUEL", "FOOD", "DRINK", "OTHER"] },
                  "memo": { "type": "string", "description": "무엇에 썼는지 20자 안" },
                  "amount": { "type": "integer", "description": "원" },
                  "payerId": { "type": "integer", "description": "낸 사람 member id. 묻는 사람이 냈으면 빼라" },
                  "sharerIds": { "type": "array", "items": { "type": "integer" },
                    "description": "몇 명끼리만 나눌 때 그 사람들. 모두면 빼라" } } } },
              { "name": "set_meet", "description": "모이는 시간·장소를 정하는 단추(방장만). 말하지 않은 칸은 빼라",
                "input_schema": { "type": "object", "properties": {
                  "time": { "type": "string", "description": "HH:MM" },
                  "place": { "type": "string" } } } },
              { "name": "set_dues", "description": "미리 걷는 회비를 정하는 단추(방장이나 지금 총무만)",
                "input_schema": { "type": "object", "required": ["amount", "collectorId"], "properties": {
                  "amount": { "type": "integer", "description": "한 사람이 낼 돈(원)" },
                  "collectorId": { "type": "integer", "description": "받는 사람. role_board 의 총무, 없으면 방장" } } } },
              { "name": "claim_shopping", "description": "장보기 한 줄을 묻는 사람이 맡거나 쓴 돈을 적는 단추. 줄마다 한 번씩",
                "input_schema": { "type": "object", "required": ["item"], "properties": {
                  "item": { "type": "string", "description": "shopping 의 items 는 key, extras 는 id" },
                  "amount": { "type": "integer", "description": "이미 사 왔으면 쓴 돈(원). 아직이면 빼라" } } } },
              { "name": "add_shopping", "description": "장보기 목록에 없는 것을 더하는 단추",
                "input_schema": { "type": "object", "required": ["label", "bring"], "properties": {
                  "label": { "type": "string", "description": "20자 안" },
                  "quantity": { "type": "string", "description": "예: 2봉. 모르면 빼라" },
                  "bring": { "type": "boolean", "description": "사지 않고 집에서 챙겨 가면 true" } } } },
              { "name": "set_my_dates", "description": "묻는 사람이 되는 날을 적는 단추. 전에 고른 날(dates)도 같이 넣어라",
                "input_schema": { "type": "object", "required": ["dates"], "properties": {
                  "dates": { "type": "array", "items": { "type": "string", "description": "YYYY-MM-DD" } } } } },
              { "name": "vote_stay", "description": "묻는 사람의 숙소 표를 넣는 단추. 어느 숙소인지 말했거나 후보마다 띄워 고르게 할 때",
                "input_schema": { "type": "object", "required": ["stayId"], "properties": {
                  "stayId": { "type": "integer" } } } },
              { "name": "nudge", "description": "할 일을 안 한 사람을 콕 찌르는 단추. 그 사람 방 화면에 알림이 뜬다",
                "input_schema": { "type": "object", "required": ["memberIds", "kind"], "properties": {
                  "memberIds": { "type": "array", "items": { "type": "integer" } },
                  "kind": { "enum": ["SURVEY", "DATES", "VOTE", "SHOPPING", "DUES", "SETTLE"] } } } },
              { "name": "claim_role", "description": "묻는 사람이 역할 하나를 맡는 단추. 총무는 방장이 묻고 자기가 맡을 때만",
                "input_schema": { "type": "object", "required": ["roleId"], "properties": {
                  "roleId": { "type": "integer", "description": "role_board 의 roles id" } } } },
              { "name": "recommend_roles", "description": "설문 답으로 모두의 역할을 다시 나누는 단추(방장만)",
                "input_schema": { "type": "object", "properties": {} } },
              { "name": "set_period", "description": "여행 날짜를 정하는 단추(방장만). 시작과 끝을 다 들었을 때만",
                "input_schema": { "type": "object", "required": ["startDate", "endDate"], "properties": {
                  "startDate": { "type": "string", "description": "YYYY-MM-DD" },
                  "endDate": { "type": "string", "description": "YYYY-MM-DD. 당일치기면 시작과 같다" } } } },
              { "name": "set_my_days", "description": "묻는 사람이 늦게 오거나 먼저 가는 날을 적는 단추. 말하지 않은 칸은 빼라",
                "input_schema": { "type": "object", "properties": {
                  "arriveOn": { "type": "string", "description": "YYYY-MM-DD" },
                  "leaveOn": { "type": "string", "description": "YYYY-MM-DD" } } } },
              { "name": "set_drinks", "description": "묻는 사람이 술을 마시는지 적는 단추. 술값을 나눌 때와 술 양에 쓴다",
                "input_schema": { "type": "object", "required": ["drinks"], "properties": {
                  "drinks": { "type": "boolean" } } } },
              { "name": "choose_car", "description": "묻는 사람이 탈 차를 고르는 단추. 기차·버스로 따로 가면 driverId 를 빼라",
                "input_schema": { "type": "object", "properties": {
                  "driverId": { "type": "integer", "description": "cars 의 driverId" } } } },
              { "name": "paid_dues", "description": "묻는 사람이 회비를 냈다고 적는 단추",
                "input_schema": { "type": "object", "properties": {} } },
              { "name": "sent_money", "description": "묻는 사람이 정산 돈을 보냈다고 적는 단추. 금액은 정산 표에서 가져온다",
                "input_schema": { "type": "object", "required": ["toId"], "properties": {
                  "toId": { "type": "integer", "description": "받은 사람 member id" } } } },
              { "name": "set_rules", "description": "돈 규칙을 정하는 단추(방장만). 말하지 않은 칸은 빼라",
                "input_schema": { "type": "object", "properties": {
                  "driverPaysFuel": { "type": "boolean", "description": "운전한 사람도 기름값을 내면 true, 빼 주면 false" },
                  "refundNoShow": { "type": "boolean", "description": "전날 빠진 사람에게 예약금을 돌려주면 true" },
                  "drinksSeparate": { "type": "boolean", "description": "술값을 마신 사람만 나누면 true" } } } },
              { "name": "decide_stay", "description": "숙소를 마지막으로 정하는 단추(방장만)",
                "input_schema": { "type": "object", "required": ["stayId"], "properties": {
                  "stayId": { "type": "integer" } } } },
              { "name": "draw_duty", "description": "설거지·불 피우기 같은 당번을 한 명 뽑는 단추. 뽑힌 사람은 개요에 나온다",
                "input_schema": { "type": "object", "required": ["duty"], "properties": {
                  "duty": { "type": "string", "description": "20자 안" } } } },
              { "name": "open_screen", "description": "그 화면을 바로 여는 단추. 다른 단추로 끝낼 수 없는 일에만",
                "input_schema": { "type": "object", "required": ["screen", "todo"], "properties": {
                  "screen": { "enum": ["OVERVIEW", "SURVEY", "ROLES", "STAYS", "SHOPPING", "RECEIPT"],
                    "description": "OVERVIEW 날짜·차·모이는 곳·방 규칙, SURVEY 설문, RECEIPT 정산" },
                  "todo": { "type": "string", "description": "거기서 할 일 20자 안. 예: 되는 날 고르기" } } } },
              { "name": "press_menu", "description": "이름 메뉴에 있는 일을 바로 하는 단추",
                "input_schema": { "type": "object", "required": ["menu"], "properties": {
                  "menu": { "enum": ["INVITE", "BIG_TEXT", "LEAVE", "LOGOUT"],
                    "description": "INVITE 친구 초대, BIG_TEXT 글씨 크게·원래대로, LEAVE 방 나가기, LOGOUT 로그아웃" } } } }
            ]
            """;

    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final TripService tripService;
    private final RoleService roleService;
    private final StayService stayService;
    private final ShoppingService shoppingService;
    private final SettleService settleService;
    private final CarService carService;

    public AssistantActions(JsonMapper jsonMapper, Validator validator, TripService tripService,
                            RoleService roleService, StayService stayService, ShoppingService shoppingService,
                            SettleService settleService, CarService carService) {
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.tripService = tripService;
        this.roleService = roleService;
        this.stayService = stayService;
        this.shoppingService = shoppingService;
        this.settleService = settleService;
        this.carService = carService;
    }

    // 단추로 만들 수 없는 부탁. 까닭은 AI 가 읽고 사람에게 풀어 말한다
    public static class NotPossible extends RuntimeException {
        public NotPossible(String reason) {
            super(reason);
        }
    }

    public JsonNode tools() {
        return jsonMapper.readTree(TOOLS);
    }

    // 여기 없는 이름이면 null
    public Action prepare(String name, JsonNode input, Long tripId, Member me) {
        try {
            return switch (name) {
                case "add_expense" -> expense(read(input, SettleDto.ExpenseRequest.class), tripId, me);
                case "set_meet" -> meet(read(input, TripDto.Meet.class), tripId, me);
                case "set_dues" -> dues(read(input, SettleDto.DuesRequest.class), tripId, me);
                case "claim_shopping" -> claim(input, tripId, me);
                case "add_shopping" -> addShopping(read(input, ShoppingDto.ExtraRequest.class));
                case "set_my_dates" -> myDates(read(input, TripDto.DatesRequest.class), me);
                case "vote_stay" -> vote(read(input, StayDto.VoteRequest.class), tripId, me);
                case "nudge" -> nudge(read(input, NudgeDto.SendRequest.class), tripId, me);
                case "claim_role" -> claimRole(read(input, RoleDto.MoveRequest.class), tripId, me);
                case "recommend_roles" -> recommendRoles(me);
                case "set_period" -> period(read(input, TripDto.PeriodRequest.class), me);
                case "set_my_days" -> myDays(read(input, TripDto.DaysRequest.class), tripId, me);
                case "set_drinks" -> drinks(read(input, TripDto.DrinksRequest.class), me);
                case "choose_car" -> chooseCar(read(input, CarDto.RideRequest.class), tripId, me);
                case "paid_dues" -> paidDues(tripId, me);
                case "sent_money" -> sentMoney(input.path("toId").asLong(), tripId, me);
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

    private Action expense(SettleDto.ExpenseRequest request, Long tripId, Member me) {
        var payerId = Objects.requireNonNullElse(request.payerId(), me.getId());
        if (!payerId.equals(me.getId()) && !settleService.board(tripId).recorderIds().contains(me.getId())) {
            throw new NotPossible("남이 낸 돈은 방장이나 총무만 적는다. 낸 사람이 직접 적으면 된다");
        }
        var memo = request.memo() == null ? "" : " · " + request.memo();
        var detail = request.kind().getLabel() + memo + " · " + names(tripId, me, List.of(payerId)) + " 님이 냄";
        if (request.sharerIds() != null && !request.sharerIds().isEmpty()) {
            detail += " · " + names(tripId, me, request.sharerIds()) + "만 나눔";
        }
        return new Action("쓴 돈 " + won(request.amount()), detail, "적기", "POST", "/expenses", request);
    }

    // 저장은 두 칸을 통째로 바꾸므로, 말하지 않은 칸은 지금 값을 그대로 넣는다
    private Action meet(TripDto.Meet request, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("모이는 시간·장소는 방장만 정한다");
        var now = tripService.find(tripId, me).meet();
        var time = request.time() == null ? now.time() : request.time();
        var place = request.place() == null ? now.place() : request.place();
        if (time == null && place == null) throw new NotPossible("시간이나 장소 가운데 하나는 있어야 한다");
        var detail = Stream.of(time, place).filter(Objects::nonNull).map(Object::toString)
                .collect(Collectors.joining(" · "));
        return new Action("모이는 곳", detail, "정하기", "PUT", "/meet", new TripDto.Meet(time, place));
    }

    private Action dues(SettleDto.DuesRequest request, Long tripId, Member me) {
        var now = settleService.board(tripId).dues();
        if (!me.isHost() && (now == null || !now.collectorId().equals(me.getId()))) {
            throw new NotPossible("회비는 방장이나 지금 총무만 정한다");
        }
        var collector = names(tripId, me, List.of(request.collectorId()));
        return new Action("회비 1인 " + won(request.amount()), collector + " 님에게 모아요", "정하기", "PUT", "/dues", request);
    }

    private Action claim(JsonNode input, Long tripId, Member me) {
        var request = read(input, ShoppingDto.ClaimRequest.class);
        var key = input.path("item").asString();
        var board = shoppingService.board(tripId);
        var line = Stream.concat(
                board.items().stream().map(item -> new ShoppingLine(item.key().name(), "/shopping/items/",
                        item.label(), item.quantity(), item.buyerId(), item.buyerName())),
                board.extras().stream().map(extra -> new ShoppingLine(extra.id().toString(), "/shopping/extras/",
                        extra.label(), extra.quantity(), extra.buyerId(), extra.buyerName())))
                .filter(each -> each.key().equals(key)).findFirst()
                .orElseThrow(() -> new NotPossible("장보기 목록에 없는 줄이다"));
        if (line.buyerId() != null && !line.buyerId().equals(me.getId())) {
            throw new NotPossible(line.buyerName() + " 님이 이미 맡았다");
        }
        var what = line.quantity() == null ? line.label() : line.label() + " " + line.quantity();
        var path = line.path() + line.key();
        if (request.amount() == null) return new Action(what, "내가 맡아요", "맡기", "PUT", path, request);
        return new Action(what, "쓴 돈 " + won(request.amount()), "적기", "PUT", path, request);
    }

    // 정해진 줄(items)과 직접 더한 줄(extras)을 같은 꼴로
    private record ShoppingLine(String key, String path, String label, String quantity, Long buyerId,
            String buyerName) {
    }

    private Action addShopping(ShoppingDto.ExtraRequest request) {
        var what = request.quantity() == null ? request.label() : request.label() + " " + request.quantity();
        return new Action(what, request.bring() ? "챙겨 갈 것에 더해요" : "살 것에 더해요", "더하기", "POST",
                "/shopping/extras", request);
    }

    private Action myDates(TripDto.DatesRequest request, Member me) {
        var days = request.dates().stream().sorted().toList();
        if (days.isEmpty() || days.get(0).isBefore(LocalDate.now())) throw new NotPossible("오늘부터 뒤의 날짜만 고를 수 있다");
        var detail = days.stream().map(KOREAN_DAY::format).collect(Collectors.joining(", "));
        return new Action("내가 되는 날", detail, "저장", "PUT", "/members/" + me.getId() + "/dates", request);
    }

    private Action vote(StayDto.VoteRequest request, Long tripId, Member me) {
        var title = stayTitle(tripId, request.stayId());
        return new Action(title, "내 표를 여기에 넣어요", "투표", "PUT", "/votes/" + me.getId(), request);
    }

    private Action decideStay(StayDto.ChooseRequest request, Long tripId, Member me) {
        if (!me.isHost()) throw new NotPossible("숙소를 마지막으로 정하는 건 방장만 한다");
        var title = stayTitle(tripId, request.stayId());
        return new Action(title, "우리 숙소로 정해요", "정하기", "PUT", "/stays/chosen", request);
    }

    private String stayTitle(Long tripId, Long stayId) {
        return stayService.board(tripId).stays().stream().filter(stay -> stay.id().equals(stayId)).findFirst()
                .orElseThrow(() -> new NotPossible("숙소 후보에 없다")).title();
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
    private Action claimRole(RoleDto.MoveRequest request, Long tripId, Member me) {
        var board = roleService.board(tripId);
        var role = board.roles().stream().filter(each -> each.id().equals(request.roleId())).findFirst()
                .orElseThrow(() -> new NotPossible("역할 목록에 없다"));
        var version = board.assignments().stream().filter(each -> each.memberId().equals(me.getId())).findFirst()
                .map(RoleDto.AssignmentView::version).orElse(null);
        return new Action(role.title(), "내 역할로 정해요", "맡기", "PATCH", "/roles/assignments/" + me.getId(),
                new RoleDto.MoveRequest(role.id(), version));
    }

    private Action recommendRoles(Member me) {
        if (!me.isHost()) throw new NotPossible("역할을 한꺼번에 나누는 건 방장만 한다. 한 사람 자리는 역할 탭에서 누구나 옮긴다");
        return new Action("역할 다시 나누기", "지금 자리를 지우고 설문 답대로 나눠요", "나누기", "POST", "/roles/recommend", null);
    }

    private Action period(TripDto.PeriodRequest request, Member me) {
        if (!me.isHost()) throw new NotPossible("여행 날짜는 방장만 정한다");
        if (request.endDate().isBefore(request.startDate()) || request.endDate().isBefore(LocalDate.now())) {
            throw new NotPossible("지난 날짜이거나 끝이 시작보다 앞이다");
        }
        var detail = KOREAN_DAY.format(request.startDate()) + " ~ " + KOREAN_DAY.format(request.endDate());
        return new Action("여행 날짜", detail, "정하기", "PUT", "/period", request);
    }

    private Action myDays(TripDto.DaysRequest request, Long tripId, Member me) {
        var trip = tripService.find(tripId, me);
        if (trip.startDate() == null) throw new NotPossible("여행 날짜가 아직 없다");
        var now = trip.members().stream().filter(member -> member.id().equals(me.getId())).findFirst().orElseThrow();
        var arrive = request.arriveOn() == null ? now.arriveOn() : request.arriveOn();
        var leave = request.leaveOn() == null ? now.leaveOn() : request.leaveOn();
        var first = Objects.requireNonNullElse(arrive, trip.startDate());
        var last = Objects.requireNonNullElse(leave, trip.endDate());
        if (first.isBefore(trip.startDate()) || last.isAfter(trip.endDate()) || last.isBefore(first)) {
            throw new NotPossible("여행 날짜(" + trip.startDate() + " ~ " + trip.endDate() + ") 안이 아니다");
        }
        var detail = KOREAN_DAY.format(first) + "에 와서 " + KOREAN_DAY.format(last) + "에 가요";
        return new Action("내가 있는 날", detail, "저장", "PUT", "/members/" + me.getId() + "/days",
                new TripDto.DaysRequest(arrive, leave));
    }

    private Action drinks(TripDto.DrinksRequest request, Member me) {
        var detail = request.drinks() ? "술 마셔요" : "술 안 마셔요";
        return new Action("나", detail, "저장", "PUT", "/members/" + me.getId() + "/drinks", request);
    }

    private Action chooseCar(CarDto.RideRequest request, Long tripId, Member me) {
        var cars = carService.cars(tripId).cars();
        if (cars.stream().anyMatch(car -> car.driverId().equals(me.getId()))) {
            throw new NotPossible("묻는 사람이 운전자라 자기 차에 탄다");
        }
        var path = "/cars/rides/" + me.getId();
        if (request.driverId() == null) {
            return new Action("따로 가요", "기름값 나누기에서 빠져요", "정하기", "PUT", path, request);
        }
        var car = cars.stream().filter(each -> each.driverId().equals(request.driverId())).findFirst()
                .orElseThrow(() -> new NotPossible("운전하는 사람의 차만 고를 수 있다"));
        return new Action(car.driverName() + " 차", "이 차에 타고 기름값을 같이 나눠요", "타기", "PUT", path, request);
    }

    private Action paidDues(Long tripId, Member me) {
        var dues = settleService.board(tripId).dues();
        if (dues == null) throw new NotPossible("걷는 회비가 없다");
        if (dues.collectorId().equals(me.getId())) throw new NotPossible("묻는 사람이 회비를 걷는 총무다");
        if (dues.paidIds().contains(me.getId())) throw new NotPossible("이미 냈다고 적혀 있다");
        return new Action("회비 " + won(dues.amount()), dues.collectorName() + " 님에게 냈어요", "냈어요", "PUT",
                "/dues/paid/" + me.getId(), null);
    }

    // 금액을 AI 에게 묻지 않는다. 정산 표의 줄을 그대로 쓴다
    private Action sentMoney(Long toId, Long tripId, Member me) {
        var transfer = settleService.board(tripId).transfers().stream()
                .filter(each -> each.fromId().equals(me.getId()) && each.toId().equals(toId)).findFirst()
                .orElseThrow(() -> new NotPossible("정산에 묻는 사람이 그 사람에게 보낼 돈이 없다"));
        return new Action(transfer.toName() + " 님께 " + won(transfer.amount()), "보냈다고 적어요", "보냈어요", "POST",
                "/payments", new SettleDto.PaymentRequest(me.getId(), toId, transfer.amount()));
    }

    private enum Screen {
        OVERVIEW("개요", ""), SURVEY("설문", "/survey"), ROLES("역할", "/roles"), STAYS("숙소", "/stays"),
        SHOPPING("장보기", "/shopping"), RECEIPT("정산", "/receipt");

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
        LEAVE("이 방 나가기", "누르면 한 번 더 물어봐요", "나가기", "#btn-leave"),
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

    private static String won(int amount) {
        return "%,d원".formatted(amount);
    }
}
