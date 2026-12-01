package com.tripmate.repository;

import com.tripmate.entity.Role;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {

    // 보드가 역할마다 할 일을 읽는다. 따로 부르면 역할 수만큼 쿼리가 나간다
    // select ... from role where trip_id = ? order by id
    @EntityGraph(attributePaths = "tasks")
    List<Role> findByTripIdOrderById(Long tripId);

    // select ... from role where id = ? and trip_id = ?
    Optional<Role> findByIdAndTripId(Long id, Long tripId);

    // select count(*) from role where trip_id = ?
    long countByTripId(Long tripId);
}
