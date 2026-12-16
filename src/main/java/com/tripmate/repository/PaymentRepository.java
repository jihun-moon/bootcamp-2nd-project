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

    // 회비를 이미 냈는지. 줄을 다 꺼내 보지 않고 있는지만 묻는다
    // select exists(select 1 from payment where trip_id = ? and sender_id = ? and receiver_id = ? and dues = true)
    boolean existsByTripIdAndSenderIdAndReceiverIdAndDuesTrue(Long tripId, Long senderId, Long receiverId);

    // 잘못 누른 회비 되돌리기
    // delete from payment where trip_id = ? and sender_id = ? and receiver_id = ? and dues = true
    void deleteByTripIdAndSenderIdAndReceiverIdAndDuesTrue(Long tripId, Long senderId, Long receiverId);

    // select ... from payment where id = ? and trip_id = ?
    Optional<Payment> findByIdAndTripId(Long id, Long tripId);
}
