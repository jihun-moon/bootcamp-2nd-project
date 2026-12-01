package com.tripmate.repository;

import com.tripmate.entity.Payment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // 줄마다 보낸·받은·누른 사람 이름이 필요하다(N+1 막기)
    // select ... from payment where trip_id = ? order by id
    @EntityGraph(attributePaths = {"sender", "receiver", "markedBy"})
    List<Payment> findByTripIdOrderById(Long tripId);

    // select ... from payment where id = ? and trip_id = ?
    Optional<Payment> findByIdAndTripId(Long id, Long tripId);
}
