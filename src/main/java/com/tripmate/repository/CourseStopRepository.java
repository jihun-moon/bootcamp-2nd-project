package com.tripmate.repository;

import com.tripmate.entity.CourseStop;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CourseStopRepository extends JpaRepository<CourseStop, Long> {

    // select ... from course_stop where trip_id = ? order by day_no, id
    List<CourseStop> findByTripIdOrderByDayNoAscIdAsc(Long tripId);

    // select ... from course_stop where trip_id = ? and day_no = ? order by id
    List<CourseStop> findByTripIdAndDayNoOrderById(Long tripId, int dayNo);
}
