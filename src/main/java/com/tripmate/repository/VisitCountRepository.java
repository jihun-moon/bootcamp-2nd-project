package com.tripmate.repository;

import com.tripmate.entity.VisitCount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

public interface VisitCountRepository extends JpaRepository<VisitCount, Long> {

    interface PlaceTotal {
        VisitCount.Place getPlace();
        long getTotal();
    }

    // 읽어서 더하면 동시에 온 사람이 서로 덮는다. DB 가 더하게 한다. 바뀐 줄 수를 돌려준다
    // update visit_count set total = total + 1 where visited_on = ? and place = ?
    @Transactional
    @Modifying
    @Query("update VisitCount v set v.total = v.total + 1 where v.visitedOn = :day and v.place = :place")
    int addOne(@Param("day") LocalDate day, @Param("place") VisitCount.Place place);

    // select place, sum(total) from visit_count where visited_on between ? and ? group by place
    @Query("""
            select v.place as place, sum(v.total) as total from VisitCount v
            where v.visitedOn between :from and :to group by v.place""")
    List<PlaceTotal> sumByPlace(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
