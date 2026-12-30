package com.tripmate.controller;

import com.tripmate.TestLogin;
import com.tripmate.entity.Expense;
import com.tripmate.entity.ExpenseKind;
import com.tripmate.entity.Payment;
import com.tripmate.repository.ExpenseRepository;
import com.tripmate.repository.PaymentRepository;
import com.tripmate.repository.TripRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 한 사람이 끝없이 눌러 방이나 줄을 쌓지 못하게 둔 상한. 보통 쓰는 양보다 넉넉하다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TripLimitTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRepository tripRepository;

    @Autowired
    ExpenseRepository expenseRepository;

    @Autowired
    PaymentRepository paymentRepository;

    @Test
    void 진행_중인_방은_한_사람이_20개까지_만든다() throws Exception {
        var session = TestLogin.as(mvc, "방찍기");
        for (int i = 0; i < 20; i++) {
            mvc.perform(post("/api/trips").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content("{ \"title\": \"방 " + i + "\" }")).andExpect(status().isCreated());
        }
        mvc.perform(post("/api/trips").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{ \"title\": \"하나 더\" }")).andExpect(status().isBadRequest());
    }

    @Test
    void 쓴_돈은_한_방에_300줄까지_적는다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var payer = trip.getMembers().get(0);
        var expenses = new ArrayList<Expense>();
        for (int i = 0; i < 300; i++) {
            expenses.add(new Expense(trip, payer, ExpenseKind.FUEL, null, 1000, Set.of()));
        }
        expenseRepository.saveAll(expenses);

        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, "재현"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"kind\": \"FUEL\", \"amount\": 2000 }"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 쓴_돈_줄을_한_사람이_다_채우지_못한다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var doyun = trip.getMembers().get(2);
        var expenses = new ArrayList<Expense>();
        for (int i = 0; i < 100; i++) {
            expenses.add(new Expense(trip, doyun, ExpenseKind.FUEL, null, 1000, Set.of()));
        }
        expenseRepository.saveAll(expenses);

        pay("도윤", "{ \"kind\": \"FUEL\", \"amount\": 2000 }", 400);
        pay("민지", "{ \"kind\": \"FUEL\", \"amount\": 2000 }", 201);
        // 방장은 도윤이 낸 돈도 대신 적는다
        pay("재현", "{ \"kind\": \"FUEL\", \"amount\": 2000, \"payerId\": 3 }", 201);
    }

    @Test
    void 모두_받았어요도_한_사람이_적는_100줄_안에서만_된다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        var host = trip.getMembers().get(0);
        var minji = trip.getMembers().get(1);
        for (int i = 0; i < 95; i++) paymentRepository.save(new Payment(trip, minji, host, minji, 100));
        pay("민지", "{ \"kind\": \"FOOD\", \"amount\": 80000 }", 201);

        // 재현은 19,500(받은 9,500 을 더 돌려준다), 나머지 여섯은 10,000 씩
        mvc.perform(post("/api/trips/1/payments/all").session(TestLogin.as(mvc, "민지"))
                        .contentType(MediaType.APPLICATION_JSON).content("{ \"sending\": false, \"total\": 79500 }"))
                .andExpect(status().isBadRequest());
        assertThat(paymentRepository.countByTripId(1L)).isEqualTo(95);
    }

    private void pay(String who, String body, int expected) throws Exception {
        mvc.perform(post("/api/trips/1/expenses").session(TestLogin.as(mvc, who))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(expected));
    }

    @Test
    void 다녀온_뒤_보낼_돈이_남은_사람은_나가지_못한다() throws Exception {
        var trip = tripRepository.findWithMembersById(1L).orElseThrow();
        trip.updatePeriod(LocalDate.now().minusDays(5), LocalDate.now().minusDays(3));
        var payer = trip.getMembers().get(0);
        var debtor = trip.getMembers().get(1);
        expenseRepository.save(new Expense(trip, payer, ExpenseKind.FOOD, null, 80000, Set.of()));

        mvc.perform(delete("/api/trips/1/members/" + debtor.getId()).session(TestLogin.as(mvc, debtor.getName())))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/trips/1/members/" + debtor.getId()).session(TestLogin.as(mvc, payer.getName())))
                .andExpect(status().isConflict());
    }

    @Test
    void 이미_끝난_날짜나_한쪽_날짜만으로는_방을_못_만든다() throws Exception {
        // 끝난 방은 20개에 안 세서, 지난 날짜를 받으면 상한이 없어진다
        var session = TestLogin.as(mvc, "방찍기");
        var today = LocalDate.now();
        newTrip(session, "\"" + today.minusDays(2) + "\"", "\"" + today.minusDays(1) + "\"", 400);
        newTrip(session, "\"" + today.plusDays(3) + "\"", "null", 400);
        newTrip(session, "\"" + today + "\"", "\"" + today + "\"", 201);
    }

    @Test
    void 안_끝난_방을_지난_날짜로_옮기지_못하지만_다녀온_방은_날짜를_고친다() throws Exception {
        var today = LocalDate.now();
        movePeriod(today.minusDays(3), today.minusDays(1), 400);
        movePeriod(today.minusDays(3), today, 200);

        tripRepository.findWithMembersById(1L).orElseThrow().updatePeriod(today.minusDays(5), today.minusDays(3));
        movePeriod(today.minusDays(6), today.minusDays(4), 200);
    }

    private void movePeriod(LocalDate start, LocalDate end, int expected) throws Exception {
        mvc.perform(put("/api/trips/1/period").session(TestLogin.as(mvc, "재현"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"startDate\": \"" + start + "\", \"endDate\": \"" + end + "\" }"))
                .andExpect(status().is(expected));
    }

    private void newTrip(MockHttpSession session, String start, String end, int expected) throws Exception {
        mvc.perform(post("/api/trips").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"title\": \"방\", \"startDate\": " + start + ", \"endDate\": " + end + " }"))
                .andExpect(status().is(expected));
    }
}
