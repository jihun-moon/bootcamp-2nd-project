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

    // select count(*) from payment where trip_id = ?   한 방에 쌓이는 줄 수 상한(SettleService)
    long countByTripId(Long tripId);

    // 회비는 총무가 사람 수만큼 눌러 주니 빼고 센다
    // select count(*) from payment where trip_id = ? and marked_by_id = ? and dues is null
    long countByTripIdAndMarkedByIdAndDuesNull(Long tripId, Long markedById);

    // 잘못 누른 회비 되돌리기. 더 걷어서 두 번 냈으면 마지막 것 하나만
    // select ... from payment where trip_id = ? and sender_id = ? and dues = true order by id desc limit 1
    Optional<Payment> findFirstByTripIdAndSenderIdAndDuesTrueOrderByIdDesc(Long tripId, Long senderId);

    // select ... from payment where id = ? and trip_id = ?
    Optional<Payment> findByIdAndTripId(Long id, Long tripId);
}
