package com.tripmate.repository;

import com.tripmate.entity.Ride;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RideRepository extends JpaRepository<Ride, Long> {

    // select ... from ride r join member m on r.member_id = m.id where m.trip_id = ?
    @EntityGraph(attributePaths = {"member", "driver"})
    List<Ride> findByMemberTripId(Long tripId);

    // select ... from ride where member_id = ?
    Optional<Ride> findByMemberId(Long memberId);

    // 나간 사람이 고른 차와 그 사람 차를 고른 줄
    // select ... from ride where member_id = ? or driver_id = ?
    List<Ride> findByMemberIdOrDriverId(Long memberId, Long driverId);
}
