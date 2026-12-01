package com.tripmate.repository;

import com.tripmate.entity.ShoppingPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ShoppingPlanRepository extends JpaRepository<ShoppingPlan, Long> {

    // select ... from shopping_plan where trip_id = ?
    Optional<ShoppingPlan> findByTripId(Long tripId);
}
