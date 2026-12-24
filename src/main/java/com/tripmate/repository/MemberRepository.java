package com.tripmate.repository;

import com.tripmate.entity.Member;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    // select count(*) from member m join trip t on t.id = m.trip_id
    //  where m.user_id = ? and m.host and not m.departed
    //    and (t.start_date is null or coalesce(t.end_date, t.start_date) >= ?)
    @Query("""
            select count(m) from Member m
            where m.user.id = :userId and m.host = true and (m.departed is null or m.departed = false)
              and (m.trip.startDate is null or coalesce(m.trip.endDate, m.trip.startDate) >= :today)""")
    long countOpenTripsHostedBy(@Param("userId") Long userId, @Param("today") LocalDate today);

    // 때맞춰 카톡 보내기를 켠 방 가운데 출발이 가깝거나 여행 중이거나 막 끝난 방
    @Query("""
            select m.trip.id from Member m
            where m.host = true and m.autoTalk = true
              and m.trip.startDate <= :lastStart
              and coalesce(m.trip.endDate, m.trip.startDate) >= :firstEnd""")
    List<Long> findAutoTalkTripIds(@Param("lastStart") LocalDate lastStart, @Param("firstEnd") LocalDate firstEnd);

    // 다른 방 참여자 id 를 넣어도 통과하지 않게 방까지 같이 본다
    // select ... from member where id = ? and trip_id = ?
    Optional<Member> findByIdAndTripId(Long id, Long tripId);

    // select ... from member left join app_user where trip_id = ? and id in (?, ?)
    @EntityGraph(attributePaths = "user")
    List<Member> findByTripIdAndIdIn(Long tripId, Collection<Long> ids);

    // select ... from member where trip_id = ? and user_id = ?
    Optional<Member> findByTripIdAndUserId(Long tripId, Long userId);

    // 첫 화면 "내 여행방". 오래된 방까지 끝없이 읽지 않게 최근 50개만
    // select ... from member where user_id = ? order by id desc limit 50
    List<Member> findTop50ByUserIdOrderByIdDesc(Long userId);

    // 탈퇴·손님 옮기기가 방마다 사람 목록을 본다. 방과 사람을 같이 읽어 방마다 따로 묻지 않게(N+1 막기)
    // select ... from member join trip join member where member.user_id = ?
    @EntityGraph(attributePaths = {"trip", "trip.members"})
    List<Member> findByUserId(Long userId);

    // select count(*) from member where survey_done = true   설문 끝낸 사람 수(TripStats)
    long countBySurveyDoneTrue();
}
