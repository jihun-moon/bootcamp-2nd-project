package com.tripmate.repository;

import com.tripmate.entity.Dues;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DuesRepository extends JpaRepository<Dues, Long> {

    // 판에 총무 이름이 필요하다
    // select ... from dues where trip_id = ?
    @EntityGraph(attributePaths = "collector")
    Optional<Dues> findByTripId(Long tripId);
}
