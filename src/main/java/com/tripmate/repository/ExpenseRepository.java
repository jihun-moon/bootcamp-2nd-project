package com.tripmate.repository;

import com.tripmate.entity.Expense;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    // 줄마다 낸 사람 이름이 필요하다(N+1 막기)
    // select ... from expense where trip_id = ? order by id
    @EntityGraph(attributePaths = {"payer", "sharerIds"})
    List<Expense> findByTripIdOrderById(Long tripId);

    // select ... from expense where id = ? and trip_id = ?
    Optional<Expense> findByIdAndTripId(Long id, Long tripId);
}
