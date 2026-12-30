package com.tripmate.service;

import com.tripmate.dto.SettleDto;
import com.tripmate.entity.AppUser;
import com.tripmate.entity.ExpenseKind;
import com.tripmate.entity.Member;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

// 사람마다 정산 화면을 보고 은행에서 다 보낸 뒤 "보냈어요"를 누른다. 모두 누르면 줄이 없고, 은행에서 오간 돈도 셈과 맞아야 한다.
// 한 줄을 누를 때마다 남은 줄의 받을 사람이 바뀌면, 앱에서는 끝났는데 은행에서는 엉뚱한 사람이 돈을 더 받은 채로 남는다
@SpringBootTest
@Transactional
class SettleTransferTest {

    private static final int ROOMS = 5;

    @Autowired
    SettleService settleService;
    @Autowired
    TripRepository trips;
    @Autowired
    AppUserRepository users;

    // 12 는 줄마다 다시 짝짓던 코드에서 5·6·8명 방이 모두 어긋나던 값이다
    private final Random random = new Random(12);
    // 참여자 id → 은행에서 보낸 돈에서 받은 돈을 뺀 것
    private final Map<Long, Integer> sentAtBank = new HashMap<>();

    @ParameterizedTest
    @ValueSource(ints = {5, 6, 8})
    void 화면대로_보내고_모두_누르면_은행에서_오간_돈도_맞다(int people) {
        for (int i = 0; i < ROOMS; i++) {
            var trip = roomOf(people);
            for (int left = 2 + random.nextInt(4); left > 0; left--) spend(trip);

            var inTurn = new ArrayList<>(trip.getMembers());
            Collections.shuffle(inTurn, random);
            for (var member : inTurn) {
                sendAll(trip, member);
                if (random.nextInt(4) == 0) spend(trip);   // 다른 사람이 보내는 사이에 누가 돈을 더 적는다
            }
            while (!settleService.board(trip.getId()).transfers().isEmpty()) {
                for (var member : inTurn) sendAll(trip, member);
            }

            // 보낼 돈을 100원 단위로 올리니 한 사람이 받는 자투리는 사람 수만큼까지다
            for (var member : inTurn) assertThat(realBalance(trip, member)).isCloseTo(0, within(100.0 * people));
        }
    }

    private Trip roomOf(int people) {
        var trip = new Trip("무작위 방", "가평", null, null);
        for (int i = 0; i < people; i++) {
            trip.addMember(users.save(AppUser.guest("친구" + i)), "친구" + i, i == 0);
        }
        return trips.saveAndFlush(trip);
    }

    // 아무나 10,000 ~ 499,000원을 냈다. 열에 셋은 몇 명끼리만 나눈다
    private void spend(Trip trip) {
        var memberIds = new ArrayList<>(trip.getMembers().stream().map(Member::getId).toList());
        Collections.shuffle(memberIds, random);
        Set<Long> sharerIds = null;
        if (random.nextInt(10) < 3) sharerIds = new HashSet<>(memberIds.subList(0, 2 + random.nextInt(2)));
        var payerId = memberIds.get(random.nextInt(memberIds.size()));
        var amount = 1_000 * (10 + random.nextInt(490));
        settleService.addExpense(trip.getId(), trip.getMembers().get(0), new SettleDto.ExpenseRequest(
                ExpenseKind.FOOD, null, amount, sharerIds, payerId, null, true, null));
    }

    // 화면에 뜬 대로 은행에서 다 보내고 돌아와, 내 줄이 없어질 때까지 맨 위 줄부터 누른다
    private void sendAll(Trip trip, Member me) {
        var board = settleService.board(trip.getId());
        for (var line : linesOf(board, me)) {
            sentAtBank.merge(line.fromId(), line.amount(), Integer::sum);
            sentAtBank.merge(line.toId(), -line.amount(), Integer::sum);
        }
        while (!linesOf(board, me).isEmpty()) {
            var line = linesOf(board, me).get(0);
            var lastPaymentId = board.payments().stream().mapToLong(SettleDto.Paid::id).max().orElse(0);
            board = settleService.markPaid(trip.getId(), me,
                    new SettleDto.PaymentRequest(line.fromId(), line.toId(), line.amount(), lastPaymentId));
        }
    }

    private static List<SettleDto.Transfer> linesOf(SettleDto.Board board, Member me) {
        return board.transfers().stream().filter(line -> line.fromId().equals(me.getId())).toList();
    }

    // 낸 돈에서 내 몫을 빼고, 은행에서 보낸 돈을 더하고 받은 돈을 뺀다. 다 끝난 사람은 0에 가깝다
    private double realBalance(Trip trip, Member me) {
        double won = sentAtBank.getOrDefault(me.getId(), 0);
        for (var line : settleService.board(trip.getId()).lines()) {
            if (line.payerId().equals(me.getId())) won += line.amount();
            if (line.sharerIds().contains(me.getId())) won -= (double) line.amount() / line.sharerIds().size();
        }
        return won;
    }
}
