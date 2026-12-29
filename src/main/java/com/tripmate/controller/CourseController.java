package com.tripmate.controller;

import com.tripmate.component.TripAccess;
import com.tripmate.dto.CourseDto;
import com.tripmate.service.CourseService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/trips/{tripId}/course")
public class CourseController {

    private final TripAccess tripAccess;
    private final CourseService courseService;

    public CourseController(TripAccess tripAccess, CourseService courseService) {
        this.tripAccess = tripAccess;
        this.courseService = courseService;
    }

    // GET: /api/trips/1/course   정한 코스. 아직 없으면 빈 목록
    @GetMapping
    public ResponseEntity<List<CourseDto.StopView>> getCourse(@PathVariable Long tripId) {
        tripAccess.requireMember(tripId);
        return ResponseEntity.ok(courseService.course(tripId));
    }

    // POST: /api/trips/1/course/recommend?thrifty=true   방장만. 저장하지 않는다. thrifty 는 돈이 덜 드는 코스
    @PostMapping("/recommend")
    public ResponseEntity<CourseDto.Recommendation> recommend(@PathVariable Long tripId,
            @RequestParam(defaultValue = "false") boolean thrifty) {
        var host = tripAccess.requireHost(tripId);
        return ResponseEntity.ok(courseService.recommend(tripId, host, thrifty));
    }

    // PUT: /api/trips/1/course  { "stops": [...] }   방장만. 통째로 바꾼다
    @PutMapping
    public ResponseEntity<List<CourseDto.StopView>> save(@PathVariable Long tripId,
            @Valid @RequestBody CourseDto.SaveRequest req) {
        tripAccess.requireHost(tripId);
        return ResponseEntity.ok(courseService.save(tripId, req));
    }
}
