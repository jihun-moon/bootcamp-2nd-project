package com.tripmate.repository;

import com.tripmate.entity.Vote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VoteRepository extends JpaRepository<Vote, Long> {

    // select ... from vote v join stay s on v.stay_id = s.id where s.trip_id = ?
    List<Vote> findByStayTripId(Long tripId);

    // select ... from vote where stay_id = ?
    List<Vote> findByStayId(Long stayId);

    // select ... from vote where member_id = ?
    Optional<Vote> findByMemberId(Long memberId);

    // delete from vote where stay_id = ?
    void deleteByStayId(Long stayId);
}
