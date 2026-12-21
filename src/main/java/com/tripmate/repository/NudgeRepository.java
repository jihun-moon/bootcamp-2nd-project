package com.tripmate.repository;

import com.tripmate.entity.Nudge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NudgeRepository extends JpaRepository<Nudge, Long> {

    // 내 화면에 띄울 것. 오래된 것은 뺀다
    // select ... from nudge where target_id = ? and created_at > ? order by id desc
    List<Nudge> findByTargetIdAndCreatedAtAfterOrderByIdDesc(Long targetId, Instant since);

    // 같은 사람을 같은 일로 방금 찔렀는지
    // select count(*) > 0 from nudge where target_id = ? and kind = ? and created_at > ?
    boolean existsByTargetIdAndKindAndCreatedAtAfter(Long targetId, Nudge.Kind kind, Instant since);

    // select ... from nudge where id = ? and target_id = ?
    Optional<Nudge> findByIdAndTargetId(Long id, Long targetId);

    // select ... from nudge where target_id = ? and kind = ?
    List<Nudge> findByTargetIdAndKind(Long targetId, Nudge.Kind kind);

    // select ... from nudge where trip_id = ?
    List<Nudge> findByTripId(Long tripId);

    // select ... from nudge where target_id = ?
    List<Nudge> findByTargetId(Long targetId);
}
