package com.tripmate.component;

import com.tripmate.entity.AppUser;
import com.tripmate.entity.Expense;
import com.tripmate.entity.ExpenseKind;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.ExpenseRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

// 출시 뒤에 볼 숫자. 예시 방(id 1)은 2027년 1월이라 아직 안 끝난 방이다
@SpringBootTest
@Transactional
class TripStatsTest {

    @Autowired
    TripStats tripStats;
    @Autowired
    TripRepository tripRepository;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    AppUserRepository appUserRepository;
    @Autowired
    ExpenseRepository expenseRepository;

    private Trip finishedTrip(String title) {
        var lastMonth = LocalDate.now().minusMonths(1);
        var trip = new Trip(title, "강릉", lastMonth, lastMonth.plusDays(1));
        var user = appUserRepository.save(new AppUser("test:" + title, "지난", null));
        trip.addMember(user, "지난", true);
        return tripRepository.save(trip);
    }

    @Test
    void 끝난_방_중_먼저_낸_돈을_적은_방만_정산까지_간_방으로_센다() {
        var before = tripStats.count();

        var settled = finishedTrip("정산한 방");
        var payer = settled.getMembers().get(0);
        expenseRepository.save(new Expense(settled, payer, ExpenseKind.FOOD, "저녁", 30000, Set.of()));
        expenseRepository.save(new Expense(settled, payer, ExpenseKind.FUEL, "기름", 20000, Set.of()));
        finishedTrip("안 적은 방");
        tripRepository.save(settled.nextTrip());

        var after = tripStats.count();
        assertThat(after.trips()).isEqualTo(before.trips() + 3);
        assertThat(after.finished()).isEqualTo(before.finished() + 2);
        assertThat(after.settled()).isEqualTo(before.settled() + 1);
        assertThat(after.sequels()).isEqualTo(before.sequels() + 1);
        assertThat(after.members()).isEqualTo(before.members() + 2);
    }

    @Test
    void 설문을_끝낸_사람만_설문_수에_들어가고_로그를_남겨도_깨지지_않는다() {
        var before = tripStats.count();
        var member = memberRepository.findById(2L).orElseThrow();
        member.finishSurvey();

        var after = tripStats.count();
        assertThat(after.surveyed()).isEqualTo(before.surveyed() + 1);
        assertThat(after.members()).isEqualTo(before.members());
        assertThatCode(tripStats::logDaily).doesNotThrowAnyException();
    }
}
