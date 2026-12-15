package com.tripmate.repository;

import com.tripmate.entity.ShoppingExtra;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShoppingExtraRepository extends JpaRepository<ShoppingExtra, Long> {

    // 줄마다 산 사람 이름이 필요해서 buyer 를 같이 읽는다(N+1 막기). 더한 차례대로
    // select ... from shopping_extra where trip_id = ? order by id
    @EntityGraph(attributePaths = "buyer")
    List<ShoppingExtra> findByTripIdOrderById(Long tripId);

    // 다른 방의 줄 번호를 넣어 고치지 못하게 방과 같이 찾는다
    // select ... from shopping_extra where id = ? and trip_id = ?
    Optional<ShoppingExtra> findByIdAndTripId(Long id, Long tripId);

    // select count(*) from shopping_extra where trip_id = ?
    long countByTripId(Long tripId);

    // select ... from shopping_extra where buyer_id = ?
    List<ShoppingExtra> findByBuyerId(Long memberId);
}
