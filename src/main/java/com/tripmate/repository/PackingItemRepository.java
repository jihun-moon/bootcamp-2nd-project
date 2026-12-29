package com.tripmate.repository;

import com.tripmate.entity.PackingItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PackingItemRepository extends JpaRepository<PackingItem, Long> {

    // select ... from packing_item where member_id = ? order by id
    List<PackingItem> findByMemberIdOrderById(Long memberId);

    // 남의 줄 번호를 넣어 고치지 못하게 나와 같이 찾는다
    // select ... from packing_item where id = ? and member_id = ?
    Optional<PackingItem> findByIdAndMemberId(Long id, Long memberId);

    // select p.* from packing_item p join member m on m.id = p.member_id where m.trip_id = ?
    List<PackingItem> findByMemberTripId(Long tripId);
}
