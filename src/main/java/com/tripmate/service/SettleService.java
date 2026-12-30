package com.tripmate.service;

import com.tripmate.dto.SettleDto;
import com.tripmate.entity.Dues;
import com.tripmate.entity.Expense;
import com.tripmate.entity.ExpenseKind;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.Payment;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.SettleLink;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AssignmentRepository;
import com.tripmate.repository.DuesRepository;
import com.tripmate.repository.ExpenseRepository;
import com.tripmate.repository.PaymentRepository;
import com.tripmate.repository.SettleLinkRepository;
import com.tripmate.repository.ShoppingClaimRepository;
import com.tripmate.repository.ShoppingExtraRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// 다녀와서 "누가 누구에게 얼마". 낸 돈(직접 적은 것 + 예전 방에서 장보기 줄마다 적은 돈)을 모두 똑같이 나누되,
// 기름값·톨비는 방 규칙이 "운전자는 안 냄"이면 기름값을 낸 사람(운전자)을 빼고,
// 술(직접 적은 술, 장보기 소주·맥주)은 규칙이 "술값은 마신 사람만"이면 "술 마셔요"인 사람끼리 나눈다.
// 보낼 돈은 많이 받을 사람부터 맞춰 보내는 횟수를 줄이고, 100원 단위로 올린다(회비처럼)
@Service
public class SettleService {

    private static final int WON_UNIT = Money.WON_UNIT;
    // 장보기 줄은 지출 종류(ExpenseKind)가 아니라서 화면이 가를 이름을 따로 둔다
    private static final String SHOPPING_KIND = "SHOPPING";
    // 한 방에 적을 수 있는 쓴 돈·보냈어요 줄. 8명이 2박 3일에 많아야 수십 줄이라 넉넉하고, 끝없이 눌러 정산 화면을 망가뜨리는 것은 막는다
    private static final int MAX_EXPENSES = 300;
    private static final int MAX_PAYMENTS = 300;
    // 한 사람이 방의 줄을 혼자 다 채우면 나머지가 못 적는다. 영수증을 모아 적는 방장·총무는 방 상한만 본다
    private static final int MAX_EACH = 100;
    private static final long MAX_TOTAL = 1_000_000_000;

    private final TripRepository tripRepository;
    private final ExpenseRepository expenseRepository;
    private final ShoppingClaimRepository claimRepository;
    private final ShoppingExtraRepository extraRepository;
    private final PaymentRepository paymentRepository;
    private final SettleLinkRepository linkRepository;
    private final DuesRepository duesRepository;
    private final CarService carService;
    private final AssignmentRepository assignmentRepository;
    private final ApplicationEventPublisher events;

    public SettleService(TripRepository tripRepository, ExpenseRepository expenseRepository,
                         ShoppingClaimRepository claimRepository, ShoppingExtraRepository extraRepository,
                         PaymentRepository paymentRepository, SettleLinkRepository linkRepository,
                         DuesRepository duesRepository, CarService carService,
                         AssignmentRepository assignmentRepository, ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.expenseRepository = expenseRepository;
        this.claimRepository = claimRepository;
        this.extraRepository = extraRepository;
        this.paymentRepository = paymentRepository;
        this.linkRepository = linkRepository;
        this.duesRepository = duesRepository;
        this.carService = carService;
        this.assignmentRepository = assignmentRepository;
        this.events = events;
    }

    // 정산 받는 링크 코드. 있으면 그대로, 없으면 만든다(몇 번 불러도 같은 코드)
    @Transactional
    public String linkCode(Long tripId) {
        lockTrip(tripId);
        return linkRepository.findByTripId(tripId)
                .orElseGet(() -> linkRepository.save(new SettleLink(tripRepository.getReferenceById(tripId))))
                .getCode();
    }

    // /s/{code} 화면. 틀린 코드는 404(있는지 없는지 말고는 아무것도 알려 주지 않는다)
    @Transactional(readOnly = true)
    public SettleDto.Shared shared(String code) {
        var trip = linkRepository.findByCode(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)).getTrip();
        var board = board(trip.getId());
        var duesPending = board.dues() != null && board.dues().pending();
        return new SettleDto.Shared(trip.getId(), trip.getTitle(), trip.getDestination(), trip.getStartDate(),
                trip.getEndDate(), board.total(), board.lines(), board.transfers(), board.payments(), duesPending);
    }

    @Transactional(readOnly = true)
    public SettleDto.Board board(Long tripId) {
        var trip = findTrip(tripId);
        var seating = carService.seating(tripId);
        var ledger = new Ledger(new HashMap<>(), new HashMap<>());
        var lines = new ArrayList<SettleDto.Line>();
        lines.addAll(splitExpenses(trip, seating, ledger));
        lines.addAll(splitShopping(trip, ledger));
        // 보낸 돈을 빼기 전 셈. 누가 누구에게 보낼지의 차례는 이것으로 정한다(transfers)
        var spent = new Ledger(new HashMap<>(ledger.paid()), new HashMap<>(ledger.owed()));
        var payments = splitPayments(tripId, ledger);

        // 정산에 나오는 사람: 지금 있는 사람 + 돈이 걸린 나간 사람
        var parties = new ArrayList<>(trip.getMembers());
        trip.getEveryone().stream().filter(m -> m.isDeparted() && ledger.involves(m)).forEach(parties::add);
        var balances = parties.stream().map(ledger::balance).toList();
        var total = lines.stream().mapToInt(SettleDto.Line::amount).sum();
        var dues = duesBoard(trip, lines, payments);
        List<SettleDto.Transfer> transfers = List.of();
        if (dues == null) transfers = transfers(parties, ledger, spent, driverByRider(seating));
        // 회비로 낸 돈을 아직 하나도 안 적었으면 회비를 통째로 돌려주라는 줄이 나와서 비워 둔다
        else if (!lines.isEmpty()) transfers = transfersWithCollector(parties, ledger, dues.collectorId());
        var leftMembers = trip.getSharers().stream().filter(Member::isDeparted)
                .map(member -> new SettleDto.LeftMember(member.getId(), nameOf(member))).toList();
        return new SettleDto.Board(total, lines, balances, transfers, payments,
                trip.getDriverPaysFuel(), trip.getDrinksSeparate(), trip.getRefundNoShow(), dues,
                recorderIds(trip), leftMembers, trip.getEveryone().stream().anyMatch(Member::isLeftAfterStart));
    }

    // 같은 사람이 낸 같은 금액이 이미 있으면 적지 않고 그 줄을 돌려준다(없으면 빈 값). 낸 사람과 총무가 같은 영수증을 따로 적으면 두 번 나뉜다. 장보기에서 적은 돈도 같이 본다.
    // 커피를 두 번 산 것처럼 정말 두 번 낸 돈도 있어서 막지 않고 화면이 한 번 묻는다. 쓴 날이 서로 다르면 다른 돈이다
    private Optional<SettleDto.Line> findSameExpense(Long tripId, Member me, SettleDto.ExpenseRequest req) {
        if (Boolean.TRUE.equals(req.sameOk())) return Optional.empty();
        var payerId = payerOf(findTrip(tripId), me, req.payerId()).getId();
        return board(tripId).lines().stream()
                .filter(line -> line.payerId().equals(payerId) && line.amount() == req.amount())
                .filter(line -> !isOtherDay(line.spentOn(), req.spentOn()))
                .findFirst();
    }

    private static boolean isOtherDay(LocalDate one, LocalDate other) {
        return one != null && other != null && !one.equals(other);
    }

    // 찾기와 적기를 한 트랜잭션에서 한다. 따로 하면 둘이 동시에 적을 때 둘 다 "없음"을 보고 두 줄이 된다
    @Transactional
    public SettleDto.AddResult addExpense(Long tripId, Member me, SettleDto.ExpenseRequest req) {
        lockTrip(tripId);
        var same = findSameExpense(tripId, me, req);
        if (same.isPresent()) return new SettleDto.AddResult(null, same.get());
        if (expenseRepository.countByTripId(tripId) >= MAX_EXPENSES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "쓴 돈은 한 방에 " + MAX_EXPENSES + "줄까지 적을 수 있어요");
        }
        // 합계를 int 로 더한다. 1억짜리를 수십 줄 적어 21억을 넘기면 정산이 음수로 뒤집힌다
        if (expenseRepository.sumAmountByTripId(tripId) + req.amount() > MAX_TOTAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "쓴 돈은 한 방에 모두 10억원까지 적을 수 있어요");
        }
        var trip = findTrip(tripId);
        if (!recorderIds(trip).contains(me.getId())
                && expenseRepository.countByTripIdAndPayerId(tripId, me.getId()) >= MAX_EACH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "쓴 돈은 한 사람이 " + MAX_EACH + "줄까지 적을 수 있어요");
        }
        var memo = req.memo() == null ? null : req.memo().strip();
        // 나눌 사람은 이 방 사람만. 남의 방 사람 id 를 넣으면 400. 떠난 뒤 나간 사람은 고를 수 있다.
        // 금액을 고치려고 지우고 다시 적을 때 빠지면 다 보낸 사람 몫이 남에게 옮겨진다
        if (req.sharerIds() != null && !idsOf(trip.getSharers()).containsAll(req.sharerIds())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 방 사람만 고를 수 있어요");
        }
        var payer = payerOf(trip, me, req.payerId());
        var expense = new Expense(trip, payer, req.kind(), memo, req.amount(), req.sharerIds());
        // 여행 밖의 날이면 날짜를 비운다. 1999년으로 적으면 늦게 온 사람이 모두 "그날 없던 사람"이 되어 몫에서 빠진다
        if (isDuringTrip(trip, req.spentOn())) expense.changeSpentOn(req.spentOn());
        expense.writeDetail(req.detail() == null || req.detail().isBlank() ? null : req.detail().strip());
        expenseRepository.save(expense);
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        // 영수증 합계를 식비 한 줄로 적었으면 장보기 쓴 돈도 적은 것이다
        if (req.kind() == ExpenseKind.FOOD) {
            events.publishEvent(new TodoDone(tripId, payer.getId(), Nudge.Kind.SHOPPING));
        }
        return new SettleDto.AddResult(board(tripId), null);
    }

    private static boolean isDuringTrip(Trip trip, LocalDate day) {
        if (day == null || trip.getStartDate() == null) return false;
        return !day.isBefore(trip.getStartDate()) && !day.isAfter(trip.getEndDate());
    }

    // 낸 사람 본인이나 방장·총무만 지운다. 총무가 대신 적은 줄을 총무가 고칠 수 있게
    @Transactional
    public SettleDto.Board removeExpense(Long tripId, Member me, Long expenseId) {
        lockTrip(tripId);
        var expense = expenseRepository.findByIdAndTripId(expenseId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var allowed = expense.getPayer().getId().equals(me.getId())
                || recorderIds(findTrip(tripId)).contains(me.getId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        expenseRepository.delete(expense);
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        return board(tripId);
    }

    // 회비 정하기·고치기: 방장, 지금 걷는 사람, 총무 역할인 사람. 총무는 이 방에 있는 사람만.
    // 여행 중에 모자라면 금액을 올린다. 이미 낸 사람에게는 더 낼 돈만 남는다(duesBoard 의 left)
    @Transactional
    public SettleDto.Board setDues(Long tripId, Member me, SettleDto.DuesRequest req) {
        lockTrip(tripId);
        var trip = findTrip(tripId);
        var current = duesRepository.findByTripId(tripId);
        var isCollector = current.map(d -> d.getCollector().getId().equals(me.getId())).orElse(false);
        if (!me.isHost() && !isCollector && !isTreasurer(me)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var collector = memberIn(trip, req.collectorId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 방 사람에게만 걷을 수 있어요"));
        current.ifPresentOrElse(d -> d.change(collector, req.amount()),
                () -> duesRepository.save(new Dues(trip, collector, req.amount())));
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        return board(tripId);
    }

    // 잘못 정했거나 안 걷기로 한 회비 없애기. 이미 낸 사람이 있으면 그 돈이 갈 곳을 잃으니 막는다
    @Transactional
    public SettleDto.Board removeDues(Long tripId, Member me) {
        lockTrip(tripId);
        var dues = duesRepository.findByTripId(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var isCollector = dues.getCollector().getId().equals(me.getId());
        if (!me.isHost() && !isCollector && !isTreasurer(me)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (board(tripId).dues().collected() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 낸 사람이 있어요");
        }
        duesRepository.delete(dues);
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        return board(tripId);
    }

    private boolean isTreasurer(Member me) {
        return assignmentRepository.findByMemberId(me.getId())
                .filter(mine -> mine.getRole().getKind() == RoleKind.TREASURER).isPresent();
    }

    // 회비 냈어요: 낸 사람 본인, 총무, 방장. 아직 더 낼 돈만큼 적으니 두 번 눌러도 한 번이다
    @Transactional
    public SettleDto.Board markDues(Long tripId, Member me, Long memberId) {
        lockTrip(tripId);
        var trip = findTrip(tripId);
        var dues = duesRepository.findByTripId(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var collector = dues.getCollector();
        checkCanMarkDues(me, memberId, collector);
        var payer = memberIn(trip, memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 방 사람만 돼요"));
        if (payer.getId().equals(collector.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "총무 몫은 이미 총무에게 있어요");
        }
        var left = board(tripId).dues().left().get(memberId);
        if (left != null) {
            var marker = memberIn(trip, me.getId()).orElseThrow();
            paymentRepository.save(Payment.dues(trip, payer, collector, marker, left));
            events.publishEvent(new TodoDone(tripId, memberId, Nudge.Kind.DUES));
            events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        }
        return board(tripId);
    }

    // 잘못 누른 회비 되돌리기: 같은 사람들(본인, 총무, 방장)
    @Transactional
    public SettleDto.Board unmarkDues(Long tripId, Member me, Long memberId) {
        lockTrip(tripId);
        var dues = duesRepository.findByTripId(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        checkCanMarkDues(me, memberId, dues.getCollector());
        paymentRepository.findFirstByTripIdAndSenderIdAndDuesTrueOrderByIdDesc(tripId, memberId)
                .ifPresent(paymentRepository::delete);
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        return board(tripId);
    }

    // 보냈어요/받았어요. 보낸 사람·받은 사람이 한 번 누르면 된다(방장은 대신 눌러 줄 수 있다).
    // 두 사람이 같이 눌렀으면 늦은 쪽은 409(canMark). 안 그러면 두 번 보낸 것이 된다.
    // 적은 금액은 받는다. 화면에 적힌 대로 보낸 사이 쓴 돈이 늘었어도 보낸 것은 사실이고, 모자란 몫은 줄로 남는다
    @Transactional
    public SettleDto.Board markPaid(Long tripId, Member me, SettleDto.PaymentRequest req) {
        lockTrip(tripId);
        checkPaymentLimit(tripId, me, 1);
        var trip = findTrip(tripId);
        var allowed = me.isHost() || me.getId().equals(req.fromId()) || me.getId().equals(req.toId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var memberById = everyoneById(trip);
        var from = memberById.get(req.fromId());
        var to = memberById.get(req.toId());
        if (from == null || to == null || from == to) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 방 두 사람 사이만 돼요");
        }
        // 앞서 보낸 사람마다 100원 단위로 올린 만큼은 줄이 줄어 있어도 받는다. 보낸 사람이 누를 때만이다.
        // 받는 사람에게도 주면 한 사람이 "보냈어요"와 "받았어요"를 번갈아 눌러 남의 빚을 조금씩 지운다
        var rounding = me.getId().equals(req.fromId()) ? WON_UNIT * trip.getEveryone().size() : 0;
        if (!canMark(board(tripId), req, rounding)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 끝났거나 금액이 바뀐 송금이에요");
        }
        paymentRepository.save(new Payment(trip, from, to, memberById.get(me.getId()), req.amount()));
        return boardAfterPayment(tripId, Set.of(from.getId()));
    }

    // 총무는 보내고 받을 줄이 사람 수만큼이라 하나씩 누르기 힘들다. 내 줄만 되고, 하나라도 못 적으면 모두 안 적는다.
    // 화면에서 본 합과 다르면 그새 누가 돈을 적었거나 상대가 먼저 누른 것이라 다시 보게 한다
    @Transactional
    public SettleDto.Board markAllPaid(Long tripId, Member me, SettleDto.AllPaidRequest req) {
        lockTrip(tripId);
        var myLines = board(tripId).transfers().stream()
                .filter(line -> me.getId().equals(req.sending() ? line.fromId() : line.toId())).toList();
        if (myLines.stream().mapToInt(SettleDto.Transfer::amount).sum() != req.total()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 끝났거나 금액이 바뀐 송금이에요");
        }
        checkPaymentLimit(tripId, me, myLines.size());
        var trip = findTrip(tripId);
        var memberById = everyoneById(trip);
        var markedBy = memberById.get(me.getId());
        paymentRepository.saveAll(myLines.stream().map(line -> new Payment(trip, memberById.get(line.fromId()),
                memberById.get(line.toId()), markedBy, line.amount())).toList());
        return boardAfterPayment(tripId, myLines.stream().map(SettleDto.Transfer::fromId).collect(Collectors.toSet()));
    }

    private void checkPaymentLimit(Long tripId, Member me, int adding) {
        if (paymentRepository.countByTripId(tripId) + adding > MAX_PAYMENTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "보냈어요는 한 방에 " + MAX_PAYMENTS + "번까지 누를 수 있어요");
        }
        if (me.isHost()) return;
        if (paymentRepository.countByTripIdAndMarkedByIdAndDuesNull(tripId, me.getId()) + adding > MAX_EACH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "보냈어요는 한 사람이 " + MAX_EACH + "번까지 누를 수 있어요");
        }
    }

    // 나간 사람도 보낼·받을 줄에 나오니 그 줄도 끝낼 수 있게 나간 사람까지 찾는다
    private static Map<Long, Member> everyoneById(Trip trip) {
        return trip.getEveryone().stream().collect(Collectors.toMap(Member::getId, m -> m));
    }

    // 두 사람에게 보낼 돈이 있으면 다 보냈을 때만 할 일이 끝난다
    private SettleDto.Board boardAfterPayment(Long tripId, Set<Long> senderIds) {
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        var board = board(tripId);
        var stillSending = board.transfers().stream().map(SettleDto.Transfer::fromId).collect(Collectors.toSet());
        senderIds.stream().filter(id -> !stillSending.contains(id))
                .forEach(id -> events.publishEvent(new TodoDone(tripId, id, Nudge.Kind.SETTLE)));
        return board;
    }

    // 둘 사이에 이만큼 보낼 줄이 있나. 누가 방을 나가면 "누가 누구에게"가 다시 짜여서, 이미 보낸 돈의 줄이 없어지기도 한다.
    // 그때는 보낸 사람의 남은 돈 안이고 받은 사람도 아직 받을 돈이 있으면 받는다. 더 받은 만큼은 받은 사람이 넘길 줄로 나온다.
    // 똑같은 송금이 벌써 적혀 있으면 두 번 누른 것이라 안 받는다
    private static boolean canMark(SettleDto.Board board, SettleDto.PaymentRequest req, int rounding) {
        // 내 화면을 읽은 뒤에 같은 두 사람 사이 송금이 적혔으면 상대가 먼저 누른 것이다
        var pressedByOther = req.lastPaymentId() != null && board.payments().stream()
                .anyMatch(paid -> !paid.dues() && paid.id() > req.lastPaymentId()
                        && paid.fromId().equals(req.fromId()) && paid.toId().equals(req.toId()));
        if (pressedByOther) return false;
        var lines = board.transfers().stream().filter(line -> line.fromId().equals(req.fromId())).toList();
        var hasLine = lines.stream()
                .anyMatch(line -> line.toId().equals(req.toId()) && req.amount() <= line.amount() + rounding);
        if (hasLine) return true;
        var marked = board.payments().stream().anyMatch(paid -> !paid.dues() && paid.amount() == req.amount()
                && paid.fromId().equals(req.fromId()) && paid.toId().equals(req.toId()));
        var receives = board.transfers().stream().anyMatch(line -> line.toId().equals(req.toId()));
        var toSend = lines.stream().mapToInt(SettleDto.Transfer::amount).sum();
        return !marked && receives && toSend > 0 && req.amount() <= toSend + rounding;
    }

    // 잘못 누른 것 되돌리기: 누른 사람, 보낸·받은 사람, 방장
    @Transactional
    public SettleDto.Board unmarkPaid(Long tripId, Member me, Long paymentId) {
        lockTrip(tripId);
        var payment = paymentRepository.findByIdAndTripId(paymentId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var mine = Stream.of(payment.getSender(), payment.getReceiver(), payment.getMarkedBy())
                .anyMatch(m -> m.getId().equals(me.getId()));
        var allowed = me.isHost() || mine;
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        paymentRepository.delete(payment);
        events.publishEvent(new TripChanged(tripId, TripChanged.SETTLE));
        return board(tripId);
    }

    // 같은 방 돈은 차례로만 적는다
    private void lockTrip(Long tripId) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 낸 사람. 비우면 나. 남의 이름으로 적기는 방장·총무만 된다: 우리 모임은 보통 총무가 영수증을 모아 적고,
    // 앱을 안 여는 친구가 장을 본 돈도 그렇게 들어온다. 아무나 되면 남 이름으로 큰돈을 적어 셈을 흔들 수 있다
    private Member payerOf(Trip trip, Member me, Long payerId) {
        if (payerId == null || payerId.equals(me.getId())) return me;
        if (!recorderIds(trip).contains(me.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return trip.getSharers().stream().filter(m -> m.getId().equals(payerId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "이 방 사람만 고를 수 있어요"));
    }

    private List<Long> recorderIds(Trip trip) {
        var ids = new ArrayList<Long>();
        trip.getMembers().stream().filter(Member::isHost).forEach(host -> ids.add(host.getId()));
        assignmentRepository.findByRoleTripIdOrderById(trip.getId()).stream()
                .filter(a -> a.getRole().getKind() == RoleKind.TREASURER && !a.getMember().isDeparted())
                .forEach(a -> ids.add(a.getMember().getId()));
        return ids;
    }

    // 여행을 떠난 뒤 보낼 돈이 남은 사람은 나가거나 방을 지울 수 없다. 방을 나간 사람에게는 보내 달라고 할 길이 없고,
    // 방을 지우면 누가 얼마를 보내야 하는지가 사라진다. 떠나기 전에는 낸 돈이 없어 막지 않는다.
    // 떠난 뒤에 들어온 사람을 방장이 빼는 것은 막지 않는다. 옛 초대 링크로 잘못 들어온 사람에게도 몫이 생겨 뺄 길이 없어진다
    @Transactional(readOnly = true)
    public void requireNothingToSend(Long tripId, Long memberId, boolean byHost) {
        var trip = findTrip(tripId);
        if (!trip.isStarted()) return;
        if (byHost && memberIn(trip, memberId).filter(Member::isJoinedAfterStart).isPresent()) return;
        var board = board(tripId);
        var owes = board.transfers().stream().anyMatch(transfer -> transfer.fromId().equals(memberId));
        // 회비만 걷고 쓴 돈을 안 적은 방은 보낼 줄을 일부러 비워 둔다(board). 그래도 회비를 받아 둔 사람은 돌려줄 돈이 있다
        var holdsDues = board.dues() != null && board.lines().isEmpty()
                && board.payments().stream().anyMatch(paid -> paid.dues() && paid.toId().equals(memberId));
        if (owes || holdsDues) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "보낼 돈을 다 보낸 뒤에 할 수 있어요");
        }
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        duesRepository.findByTripId(e.tripId()).ifPresent(duesRepository::delete);
        linkRepository.findByTripId(e.tripId()).ifPresent(linkRepository::delete);
        paymentRepository.deleteAll(paymentRepository.findByTripIdOrderById(e.tripId()));
        expenseRepository.deleteAll(expenseRepository.findByTripIdOrderById(e.tripId()));
    }

    // 옛 정산 링크는 404 가 되고, 다음에 정산을 보낼 때 새 링크가 생긴다
    @EventListener
    public void onMemberKicked(MemberKicked e) {
        linkRepository.findByTripId(e.tripId()).ifPresent(linkRepository::delete);
    }

    // 여행을 떠난 뒤에 누가 나가면 그때까지 적은 돈을 지금 나눈 사람으로 굳힌다. 나간 뒤에 적는 돈은 남은 사람끼리 나눈다.
    // 기름값은 차와 역할을 보고 나누니, 다른 기능이 나간 사람의 차·역할을 지우기 전에 먼저 돈다
    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void keepSharers(MemberLeaving e) {
        if (!memberIn(findTrip(e.tripId()), e.memberId()).orElseThrow().isShareKept()) return;
        var sharerIdsByExpense = board(e.tripId()).lines().stream().filter(line -> !line.shopping())
                .collect(Collectors.toMap(SettleDto.Line::id, SettleDto.Line::sharerIds));
        expenseRepository.findByTripIdOrderById(e.tripId())
                .forEach(expense -> expense.keepSharers(sharerIdsByExpense.get(expense.getId())));
    }

    // 같은 사람의 두 자리를 합치면 새 자리로 낸 돈·보낸 돈·나눌 몫을 남는 자리로 옮긴다. 안 그러면 낸 회비를 또 내라고 한다
    @EventListener
    public void onMembersMerging(MembersMerging e) {
        expenseRepository.findByTripIdOrderById(e.tripId()).forEach(it -> it.moveMember(e.copy(), e.original()));
        paymentRepository.findByTripIdOrderById(e.tripId()).forEach(it -> it.moveMember(e.copy(), e.original()));
    }

    // 총무가 방을 나가면 회비 설정만 지운다(방장이 새 총무로 다시 정한다). 이미 낸 회비는 보낸 돈으로 남아
    // 정산에서 나간 총무가 돌려줄 줄로 나온다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        duesRepository.findByTripId(e.tripId())
                .filter(d -> d.getCollector().getId().equals(e.memberId()))
                .ifPresent(duesRepository::delete);
    }

    // 직접 적은 돈. 종류마다 나눌 사람이 규칙에 따라 다르다
    private List<SettleDto.Line> splitExpenses(Trip trip, CarService.Seating seating, Ledger ledger) {
        var members = trip.getMembers();
        var expenses = expenseRepository.findByTripIdOrderById(trip.getId());
        var driversExempt = trip.isDriverExemptFromFuel();
        var fuelSharers = fuelSharers(members, expenses, seating, driversExempt);
        var drinkers = drinkers(trip, members);
        var staySharers = staySharers(trip);
        var headcount = trip.getSharers().size();
        var lines = new ArrayList<SettleDto.Line>();
        for (var expense : expenses) {
            var payer = expense.getPayer();
            var payerCarIds = seating.cars().get(payer.getId());
            var defaultSharers = switch (expense.getKind()) {
                case FUEL -> payerCarIds == null
                        ? fuelSharers
                        : carSharers(members, payerCarIds, payer.getId(), driversExempt);
                case RENT -> rentSharers(members, seating);
                case DRINK -> drinkers;
                case STAY -> staySharers;
                default -> members;
            };
            // 직접 고른 사람이 있으면 그 사람들끼리. 다 빠졌으면 기본대로
            var picked = pickedSharers(trip, expense);
            var sharers = picked.isEmpty() ? withoutAway(defaultSharers, expense) : picked;

            ledger.split(payer, expense.getAmount(), sharers);

            // 기름값처럼 규칙이나 차 때문에 몇 명이 빠진 줄도 "3명만"이라고 보인다. 숨기면 운전을 바꿔 몫을 옮겨도 모른다
            var sharedBy = sharers.size() < headcount ? sharers.size() : null;
            lines.add(new SettleDto.Line(expense.getId(), payer.getId(), nameOf(payer), expense.getKind().name(),
                    labelOf(expense), expense.getAmount(), false, sharedBy, expense.getSpentOn(), idsOf(sharers),
                    expense.getDetail()));
        }
        return lines;
    }

    // 직접 고른(또는 굳힌) 사람 가운데 몫을 지는 사람. 떠나기 전에 나간 사람은 빠지고, 숙소만 "예약금 안 돌려줘요"면 남는다
    private static List<Member> pickedSharers(Trip trip, Expense expense) {
        var stayOwed = expense.getKind() == ExpenseKind.STAY && trip.isStayOwedAfterLeaving();
        return trip.getEveryone().stream()
                .filter(member -> expense.getSharerIds().contains(member.getId()))
                .filter(member -> member.isSharer() || (stayOwed && member.isStayOwed()))
                .toList();
    }

    // 그날 아직 안 왔거나 벌써 간 사람은 뺀다. 숙소는 방을 통째로 빌려서 그대로 다 같이.
    // 다 빠지면(날짜를 잘못 골랐을 때) 기본대로
    private static List<Member> withoutAway(List<Member> sharers, Expense expense) {
        if (expense.getKind() == ExpenseKind.STAY) return sharers;
        var here = sharers.stream().filter(m -> !m.isAwayOn(expense.getSpentOn())).toList();
        return here.isEmpty() ? sharers : here;
    }

    // "기름값·톨비 · 주유" 처럼 종류 뒤에 적은 글을 붙인다. 글이 없으면 종류만
    private static String labelOf(Expense expense) {
        var kindLabel = expense.getKind().getLabel();
        var memo = expense.getMemo();
        return memo == null || memo.isBlank() ? kindLabel : kindLabel + " · " + memo;
    }

    // 기름값을 낸 사람 = 운전한 사람. 규칙이 "운전자는 안 냄"이면 기름값 몫에서 뺀다(다 빠지면 모두가 낸다).
    // 차 나누기(CarService)가 있으면 기름값은 그 차에 탄 사람끼리(carSharers) 나누고, 이 목록은 차가 없을 때 쓴다.
    // 기차로 따로 간 사람은 기름값을 내지 않는다
    private static List<Member> fuelSharers(List<Member> members, List<Expense> expenses,
            CarService.Seating seating, boolean driversExempt) {
        var fuelPayerIds = expenses.stream().filter(e -> e.getKind() == ExpenseKind.FUEL)
                .map(e -> e.getPayer().getId()).collect(Collectors.toSet());
        var sharers = members.stream().filter(m -> !seating.separate().contains(m.getId()))
                .filter(m -> !driversExempt || !fuelPayerIds.contains(m.getId())).toList();
        return sharers.isEmpty() ? members : sharers;
    }

    // 렌트비: 차가 두 대여도 합쳐서 나눈다. 차마다 값이 달라도 누가 어느 차에 탔는지는 우연이다.
    // 운전한 사람도 같이 내고, 기차로 따로 간 사람만 빠진다(다 따로 갔으면 모두)
    private static List<Member> rentSharers(List<Member> members, CarService.Seating seating) {
        var riders = members.stream().filter(m -> !seating.separate().contains(m.getId())).toList();
        return riders.isEmpty() ? members : riders;
    }

    // 술: 규칙을 켰을 때만 마시는 사람끼리(아무도 안 마시면 모두)
    private static List<Member> drinkers(Trip trip, List<Member> members) {
        var drinkersOnly = trip.isDrinksSplitAmongDrinkers();
        var drinkers = members.stream().filter(m -> !drinkersOnly || m.drinks()).toList();
        return drinkers.isEmpty() ? members : drinkers;
    }

    // 숙소: 나간 사람도 먼저 낸 돈·보낸 돈은 남는다. 규칙이 "전날 빠지면 예약금 안 돌려줘요"면 숙소 몫도 그대로 진다
    private static List<Member> staySharers(Trip trip) {
        var sharers = new ArrayList<>(trip.getMembers());
        if (trip.isStayOwedAfterLeaving()) {
            trip.getEveryone().stream().filter(Member::isStayOwed).forEach(sharers::add);
        }
        return sharers;
    }

    // 장보기 "내가 살게"에 적은 돈. 소주·맥주 줄은 술처럼 나눈다.
    // 알고 둔 한계: 예전 방에만 있는 돈이고 나눈 사람을 저장하지 않아, 누가 나가도 굳지 않고 그때그때 다시 나눈다
    private List<SettleDto.Line> splitShopping(Trip trip, Ledger ledger) {
        var members = trip.getSharers();
        var drinkers = drinkers(trip, members);
        var lines = new ArrayList<SettleDto.Line>();
        for (var claim : claimRepository.findByTripId(trip.getId())) {
            if (claim.getAmount() == null || claim.getAmount() <= 0) continue;
            var buyer = claim.getMember();
            var sharers = claim.getItem().isDrink() ? drinkers : members;
            ledger.split(buyer, claim.getAmount(), sharers);
            lines.add(new SettleDto.Line(null, buyer.getId(), nameOf(buyer), SHOPPING_KIND,
                    "장보기 · " + claim.getItem().getLabel(), claim.getAmount(), true, null, null, idsOf(sharers), null));
        }
        // 직접 더한 줄은 무엇인지 모르니 모두가 똑같이 나눈다
        for (var extra : extraRepository.findByTripIdOrderById(trip.getId())) {
            if (extra.getAmount() == null || extra.getAmount() <= 0) continue;
            var buyer = extra.getBuyer();
            ledger.split(buyer, extra.getAmount(), members);
            lines.add(new SettleDto.Line(null, buyer.getId(), nameOf(buyer), SHOPPING_KIND,
                    "장보기 · " + extra.getLabel(), extra.getAmount(), true, null, null, idsOf(members), null));
        }
        return lines;
    }

    // 보냈어요/받았어요: 보낸 사람이 받은 사람 몫을 낸 것으로 셈한다. 그러면 남은 보낼 줄에서 저절로 빠진다
    private List<SettleDto.Paid> splitPayments(Long tripId, Ledger ledger) {
        var rows = new ArrayList<SettleDto.Paid>();
        for (var payment : paymentRepository.findByTripIdOrderById(tripId)) {
            var sender = payment.getSender();
            var receiver = payment.getReceiver();
            var markedBy = payment.getMarkedBy();
            ledger.split(sender, payment.getAmount(), List.of(receiver));
            rows.add(new SettleDto.Paid(payment.getId(), sender.getId(), nameOf(sender), receiver.getId(),
                    nameOf(receiver), payment.getAmount(), markedBy.getId(), nameOf(markedBy), payment.isDues()));
        }
        return rows;
    }

    // 회비 화면. 여행이 끝나기 전(pending)에는 보낼 줄 대신 "다녀와서 남은 회비를 나눠요"로 보인다. 회비가 없으면 null
    // 도중에 총무를 바꿔도 먼저 낸 회비는 낸 것으로 친다. 앞 총무가 들고 있는 돈은 정산에서 새 총무에게 넘긴다
    private SettleDto.Dues duesBoard(Trip trip, List<SettleDto.Line> lines, List<SettleDto.Paid> payments) {
        var dues = duesRepository.findByTripId(trip.getId()).orElse(null);
        if (dues == null) return null;
        var collector = dues.getCollector();
        var memberIds = idsOf(trip.getMembers());
        var paidByMember = payments.stream()
                .filter(paid -> paid.dues() && memberIds.contains(paid.toId()))
                .filter(paid -> !paid.fromId().equals(collector.getId()))
                .collect(Collectors.groupingBy(SettleDto.Paid::fromId, Collectors.summingInt(SettleDto.Paid::amount)));
        var paidIds = new ArrayList<Long>();
        var left = new HashMap<Long, Integer>();
        for (var memberId : memberIds) {
            if (memberId.equals(collector.getId())) continue;
            var rest = dues.getAmount() - paidByMember.getOrDefault(memberId, 0);
            if (rest > 0) left.put(memberId, rest);
            else paidIds.add(memberId);
        }
        var collected = paidByMember.values().stream().mapToInt(Integer::intValue).sum();
        var spent = lines.stream().filter(line -> line.payerId().equals(collector.getId()))
                .mapToInt(SettleDto.Line::amount).sum();
        var end = trip.getEndDate();
        var pending = end == null || end.isAfter(LocalDate.now());
        return new SettleDto.Dues(dues.getAmount(), collector.getId(), nameOf(collector), paidIds, left,
                collected, spent, pending);
    }

    // 그 차에 탄 사람(운전자 빼기 규칙이면 운전자 빼고). 혼자 탄 차면 운전자 혼자
    private static List<Member> carSharers(List<Member> members, Set<Long> car, Long driverId, boolean driversExempt) {
        var riders = members.stream().filter(m -> car.contains(m.getId()))
                .filter(m -> !driversExempt || !m.getId().equals(driverId)).toList();
        return riders.isEmpty() ? members.stream().filter(m -> m.getId().equals(driverId)).toList() : riders;
    }

    // 탄 사람 id -> 그 차 운전자 id
    private static Map<Long, Long> driverByRider(CarService.Seating seating) {
        var driverByRider = new HashMap<Long, Long>();
        seating.cars().forEach((driver, riders) -> riders.stream().filter(rider -> !rider.equals(driver))
                .forEach(rider -> driverByRider.put(rider, driver)));
        return driverByRider;
    }

    private static List<Long> idsOf(List<Member> members) {
        return members.stream().map(Member::getId).toList();
    }

    private static String nameOf(Member member) {
        return member.isDeparted() ? member.getName() + "(나감)" : member.getName();
    }

    // 사람 id -> 낸 돈, 진 몫. 셋이 나누면 원 아래가 생겨 double 로 들고, 내보낼 때 원·100원 단위로 맞춘다
    private record Ledger(Map<Long, Double> paid, Map<Long, Double> owed) {

        // 낸 사람에게 낸 돈을 적고, 나눌 사람마다 똑같은 몫을 진 돈으로 적는다
        void split(Member payer, int amount, List<Member> sharers) {
            paid.merge(payer.getId(), (double) amount, Double::sum);
            var each = (double) amount / sharers.size();
            sharers.forEach(m -> owed.merge(m.getId(), each, Double::sum));
        }

        boolean involves(Member member) {
            return paid.containsKey(member.getId()) || owed.containsKey(member.getId());
        }

        // + 면 받을 돈, - 면 보낼 돈
        double diff(Member member) {
            return paid.getOrDefault(member.getId(), 0.0) - owed.getOrDefault(member.getId(), 0.0);
        }

        SettleDto.Balance balance(Member member) {
            var paidSum = paid.getOrDefault(member.getId(), 0.0);
            var owedSum = owed.getOrDefault(member.getId(), 0.0);
            return new SettleDto.Balance(member.getId(), nameOf(member), (int) Math.round(paidSum),
                    (int) Math.round(owedSum));
        }
    }

    // 아직 받을(보낼) 돈이 남은 사람. 짝지어 보낼 때마다 left 가 준다
    private static class Remaining {
        final Member member;
        double left;
        // 앞 줄에서 100원 단위로 올려 더 보낸 돈. 다음 줄에서 뺀다
        double overpaid;

        Remaining(Member member, double left) {
            this.member = member;
            this.left = left;
        }
    }

    // 받을 사람과 보낼 사람을 큰 금액부터 짝짓는다. 8명이면 보내는 줄이 많아야 7줄.
    // 차를 나눴으면 먼저 탄 사람이 자기 차 운전자에게 보낸다. 큰 금액끼리만 짝지으면 합은 맞아도 남의 차 운전자에게
    // 보내는 줄이 나와 헷갈린다. driverByRider = 탄 사람 id -> 그 차 운전자 id
    // 알고 둔 한계: 보내는 사람마다 100원 단위로 올려서 받는 사람이 몇십 원 더 받는다(10,000 ÷ 3 → 3,400 × 2 = 6,800).
    //   회비를 100원 단위로 걷는 관습을 따른 것이고, 남는 자투리는 100원 아래라 끝난 것으로 본다
    private static List<SettleDto.Transfer> transfers(List<Member> members, Ledger ledger, Ledger spent,
            Map<Long, Long> driverByRider) {
        var creditors = new ArrayList<Remaining>();
        var debtors = new ArrayList<Remaining>();
        for (var member : members) {
            var diff = ledger.diff(member);
            if (diff >= WON_UNIT) creditors.add(new Remaining(member, diff));
            else if (diff <= -WON_UNIT) debtors.add(new Remaining(member, -diff));
        }
        var out = new ArrayList<SettleDto.Transfer>();
        // 1. 같은 차: 탄 사람 -> 그 차 운전자(운전자가 받을 사람일 때만)
        for (var from : debtors) {
            var driverId = driverByRider.get(from.member.getId());
            if (driverId == null) continue;
            creditors.stream().filter(to -> to.member.getId().equals(driverId)).findFirst()
                    .ifPresent(to -> send(from, to, out));
        }
        // 2. 남은 것은 큰 금액끼리. 남은 금액으로 차례를 정하면 한 줄을 누를 때마다 남은 줄의 받을 사람이 바뀐다
        var byDebt = Comparator.comparingDouble((Remaining remaining) -> spent.diff(remaining.member));
        var restTo = creditors.stream().filter(r -> r.left >= WON_UNIT).sorted(byDebt.reversed()).toList();
        var restFrom = debtors.stream().filter(r -> r.left >= WON_UNIT).sorted(byDebt).toList();
        int toIndex = 0, fromIndex = 0;
        while (toIndex < restTo.size() && fromIndex < restFrom.size()) {
            send(restFrom.get(fromIndex), restTo.get(toIndex), out);
            if (restTo.get(toIndex).left < WON_UNIT) toIndex++;
            if (restFrom.get(fromIndex).left < WON_UNIT) fromIndex++;
        }
        return out;
    }

    // 회비를 걷은 방은 모두 총무하고만 주고받는다. 회비는 총무에게 냈는데 남은 돈을 다른 사람 셋에게서 나눠 받으라고
    // 하면 헷갈린다. 돌려줄 때는 100원 아래를 버려, 총무가 사람마다 몇십 원씩 더 내지 않게 한다
    private static List<SettleDto.Transfer> transfersWithCollector(List<Member> members, Ledger ledger,
            Long collectorId) {
        var collector = members.stream().filter(m -> m.getId().equals(collectorId)).findFirst().orElseThrow();
        var out = new ArrayList<SettleDto.Transfer>();
        for (var member : members) {
            var diff = ledger.diff(member);
            if (member == collector || Math.abs(diff) < WON_UNIT) continue;
            if (diff < 0) {
                out.add(new SettleDto.Transfer(member.getId(), nameOf(member),
                        collectorId, nameOf(collector), Money.roundUpToHundred(-diff)));
            } else {
                out.add(new SettleDto.Transfer(collectorId, nameOf(collector),
                        member.getId(), nameOf(member), Money.roundDownToHundred(diff)));
            }
        }
        return out;
    }

    private static void send(Remaining from, Remaining to, List<SettleDto.Transfer> out) {
        var amount = Math.min(to.left, from.left);
        // 줄마다 따로 올리면 두 줄에서 100원 넘게 더 보내, 다 보낸 뒤에 거꾸로 받을 줄이 생긴다
        var won = Money.roundUpToHundred(amount - from.overpaid);
        from.overpaid += won - amount;
        if (won > 0) out.add(new SettleDto.Transfer(from.member.getId(), nameOf(from.member),
                to.member.getId(), nameOf(to.member), won));
        to.left -= amount;
        from.left -= amount;
    }

    private Trip findTrip(Long tripId) {
        return tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static Optional<Member> memberIn(Trip trip, Long memberId) {
        return trip.getMembers().stream().filter(m -> m.getId().equals(memberId)).findFirst();
    }

    // 회비 냈어요·되돌리기는 낸 사람 본인, 총무, 방장만
    private static void checkCanMarkDues(Member me, Long memberId, Member collector) {
        var allowed = me.isHost() || me.getId().equals(memberId) || me.getId().equals(collector.getId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
