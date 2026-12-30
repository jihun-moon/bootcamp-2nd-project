package com.tripmate.repository;

import com.tripmate.entity.Expense;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    // 줄마다 낸 사람 이름이 필요하다(N+1 막기)
    // select ... from expense where trip_id = ? order by id
    @EntityGraph(attributePaths = {"payer", "sharerIds"})
    List<Expense> findByTripIdOrderById(Long tripId);

    // select count(*) from expense where trip_id = ?   한 방에 쌓이는 줄 수 상한(SettleService)
    long countByTripId(Long tripId);

    // select count(*) from expense where trip_id = ? and payer_id = ?
    long countByTripIdAndPayerId(Long tripId, Long payerId);

    // select coalesce(sum(amount), 0) from expense where trip_id = ?
    @Query("select coalesce(sum(e.amount), 0) from Expense e where e.trip.id = :tripId")
    long sumAmountByTripId(@Param("tripId") Long tripId);

    // select ... from expense where id = ? and trip_id = ?
    Optional<Expense> findByIdAndTripId(Long id, Long tripId);

    // 끝난 방 가운데 먼저 낸 돈을 한 줄이라도 적은 방 수(TripStats). 이름 규칙으로는 distinct 개수를 못 센다
    // select count(distinct e.trip_id) from expense e join trip t where coalesce(t.end_date, t.start_date) < ?
    @Query("""
            select count(distinct e.trip.id) from Expense e
            where coalesce(e.trip.endDate, e.trip.startDate) < :today
            """)
    long countFinishedTripsWithExpense(@Param("today") LocalDate today);
}
