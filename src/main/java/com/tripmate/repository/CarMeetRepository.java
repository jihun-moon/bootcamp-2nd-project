package com.tripmate.repository;

import com.tripmate.entity.CarMeet;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CarMeetRepository extends JpaRepository<CarMeet, Long> {

    // select ... from car_meet c join member m on c.driver_id = m.id where m.trip_id = ?
    @EntityGraph(attributePaths = "driver")
    List<CarMeet> findByDriverTripId(Long tripId);

    // select ... from car_meet where driver_id = ?
    Optional<CarMeet> findByDriverId(Long driverId);
}
