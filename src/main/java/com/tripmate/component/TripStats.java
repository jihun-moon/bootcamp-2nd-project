package com.tripmate.component;

import com.tripmate.repository.ExpenseRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

// 출시 뒤 무엇을 고칠지 정할 숫자 셋을 하루 한 번 로그에 남긴다. 사람이 아니라 방·사람 수만 센다(개인정보 없음)
// 1. 방에 들어온 사람 중 설문을 끝낸 비율   2. 끝난 방 중 먼저 낸 돈을 적은(정산까지 간) 비율   3. 2탄 방 수
@Component
public class TripStats {

    private static final Logger log = LoggerFactory.getLogger(TripStats.class);

    private final TripRepository tripRepository;
    private final MemberRepository memberRepository;
    private final ExpenseRepository expenseRepository;

    public TripStats(TripRepository tripRepository, MemberRepository memberRepository,
                     ExpenseRepository expenseRepository) {
        this.tripRepository = tripRepository;
        this.memberRepository = memberRepository;
        this.expenseRepository = expenseRepository;
    }

    // 예) Numbers[trips=120, members=780, surveyed=610, finished=40, settled=28, sequels=6]
    public record Numbers(long trips, long members, long surveyed, long finished, long settled, long sequels) {}

    public Numbers count() {
        var today = LocalDate.now();
        return new Numbers(tripRepository.count(), memberRepository.count(), memberRepository.countBySurveyDoneTrue(),
                tripRepository.countByEndDateBefore(today), expenseRepository.countFinishedTripsWithExpense(today),
                tripRepository.countByPreviousTripIdNotNull());
    }

    // 매일 새벽 4시 30분(오래된 방 지우기 뒤). 로그 한 줄: 방 120 · 설문 610/780(78%) · 정산 28/40(70%) · 2탄 6
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void logDaily() {
        var numbers = count();
        log.info("방 {} · 설문 {}/{}({}%) · 정산 {}/{}({}%) · 2탄 {}", numbers.trips(),
                numbers.surveyed(), numbers.members(), percent(numbers.surveyed(), numbers.members()),
                numbers.settled(), numbers.finished(), percent(numbers.settled(), numbers.finished()),
                numbers.sequels());
    }

    private static long percent(long part, long whole) {
        return whole == 0 ? 0 : Math.round(part * 100.0 / whole);
    }
}
