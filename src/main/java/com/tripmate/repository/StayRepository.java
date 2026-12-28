package com.tripmate.repository;

import com.tripmate.entity.Stay;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StayRepository extends JpaRepository<Stay, Long> {

    // 매트릭스는 숙소마다 조건을 다 보여 준다. 따로 부르면 숙소 수만큼 쿼리가 나간다
    // select ... from stay where trip_id = ? order by id
    @EntityGraph(attributePaths = "amenities")
    List<Stay> findByTripIdOrderById(Long tripId);

    // select count(*) from stay where trip_id = ?
    long countByTripId(Long tripId);

    // select exists(select 1 from stay where trip_id = ? and url = ?)
    boolean existsByTripIdAndUrl(Long tripId, String url);

    // select ... from stay where id = ? and trip_id = ?
    Optional<Stay> findByIdAndTripId(Long id, Long tripId);

    // select ... from stay where added_by_id = ?
    List<Stay> findByAddedById(Long memberId);

    // select ... from stay where trip_id = ? and chosen = true limit 1
    Optional<Stay> findFirstByTripIdAndChosenTrue(Long tripId);

    // select exists(select 1 from stay where trip_id = ? and chosen = true)
    boolean existsByTripIdAndChosenTrue(Long tripId);
}
