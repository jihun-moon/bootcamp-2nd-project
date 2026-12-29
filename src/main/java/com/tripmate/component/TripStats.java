package com.tripmate.component;

import com.tripmate.entity.VisitCount.Place;
import com.tripmate.repository.ExpenseRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.TripRepository;
import com.tripmate.service.VisitService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

// 출시 뒤 무엇을 고칠지 정할 숫자를 하루 한 번 로그에 남긴다. 사람이 아니라 방·사람 수만 센다(개인정보 없음)
// 1. 방에 들어온 사람 중 설문을 끝낸 비율   2. 끝난 방 중 먼저 낸 돈을 적은(정산까지 간) 비율   3. 2탄 방 수
// 4. 소개 페이지를 연 사람이 어디까지 가고 방을 만드는지(지난 이레)
@Component
public class TripStats {

    private static final Logger log = LoggerFactory.getLogger(TripStats.class);

    private final TripRepository tripRepository;
    private final MemberRepository memberRepository;
    private final ExpenseRepository expenseRepository;
    private final VisitService visitService;

    public TripStats(TripRepository tripRepository, MemberRepository memberRepository,
                     ExpenseRepository expenseRepository, VisitService visitService) {
        this.tripRepository = tripRepository;
        this.memberRepository = memberRepository;
        this.expenseRepository = expenseRepository;
        this.visitService = visitService;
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
        log.info(visitLine(LocalDate.now(VisitService.KOREA)));
    }

    // 하루 방문은 적어서 비율이 널뛴다. 어제까지 이레를 더해 본다. 백분율은 모두 첫 화면을 연 수에 대한 것이다.
    // 체험 방이나 방 만들기를 주소로 바로 연 사람도 세므로 100%를 넘을 수 있다
    public String visitLine(LocalDate today) {
        var totals = visitService.sum(today.minusDays(7), today.minusDays(1));
        var home = totals.get(Place.HOME);
        return "이레 동안 첫 화면 " + home
                + " · 영상 끝까지 " + withPercent(totals.get(Place.FILM), home)
                + " · 체험 방 " + withPercent(totals.get(Place.DEMO), home)
                + " · 방 만들기 화면 " + withPercent(totals.get(Place.NEW_TRIP), home)
                + " · 만든 방 " + withPercent(totals.get(Place.TRIP), home);
    }

    private static String withPercent(long part, long whole) {
        return part + "(" + percent(part, whole) + "%)";
    }

    private static long percent(long part, long whole) {
        return whole == 0 ? 0 : Math.round(part * 100.0 / whole);
    }
}
