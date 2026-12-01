package com.tripmate.repository;

import com.tripmate.entity.SettleLink;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SettleLinkRepository extends JpaRepository<SettleLink, Long> {

    // select ... from settle_link where trip_id = ?
    Optional<SettleLink> findByTripId(Long tripId);

    // 화면 머리에 방 이름·날짜가 필요하다
    // select ... from settle_link where code = ?
    @EntityGraph(attributePaths = "trip")
    Optional<SettleLink> findByCode(String code);
}
