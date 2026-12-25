package com.tripmate.repository;

import com.tripmate.entity.Nudge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NudgeRepository extends JpaRepository<Nudge, Long> {

    // 내 화면에 띄울 것. 오래된 것은 뺀다
    // select ... from nudge where target_id = ? and created_at > ? order by id desc
    List<Nudge> findByTargetIdAndCreatedAtAfterOrderByIdDesc(Long targetId, Instant since);

    // 이 방에서 같은 일로 방금 찔린 것. 여럿을 한 번에 찔러도 사람마다 따로 묻지 않는다
    // select ... from nudge where trip_id = ? and kind = ? and created_at > ?
    List<Nudge> findByTripIdAndKindAndCreatedAtAfter(Long tripId, Nudge.Kind kind, Instant since);

    // 때맞춰 보내기가 오늘 손으로 이미 카톡을 보낸 사람을 뺄 때
    // select ... from nudge where trip_id = ? and kind in (?, ?) and talked = true and created_at > ?
    List<Nudge> findByTripIdAndKindInAndTalkedTrueAndCreatedAtAfter(Long tripId, Collection<Nudge.Kind> kinds,
                                                                    Instant since);

    // select ... from nudge where id = ? and target_id = ?
    Optional<Nudge> findByIdAndTargetId(Long id, Long targetId);

    // select ... from nudge where target_id = ? and kind = ?
    List<Nudge> findByTargetIdAndKind(Long targetId, Nudge.Kind kind);

    // select ... from nudge where trip_id = ? and kind = ?
    List<Nudge> findByTripIdAndKind(Long tripId, Nudge.Kind kind);

    // select ... from nudge where trip_id = ?
    List<Nudge> findByTripId(Long tripId);

    // select ... from nudge where target_id = ?
    List<Nudge> findByTargetId(Long targetId);
}
