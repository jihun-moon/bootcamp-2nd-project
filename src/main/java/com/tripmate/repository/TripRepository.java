package com.tripmate.repository;

import com.tripmate.entity.Trip;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TripRepository extends JpaRepository<Trip, Long> {

    // 참여자와 그 계정(프로필 사진)을 따로 부르면 사람 수만큼 쿼리가 나간다. 한 번에 같이 읽는다
    // select ... from trip t left join member m on m.trip_id = t.id
    //   left join app_user u on m.user_id = u.id where t.id = ?
    @EntityGraph(attributePaths = {"members", "members.user"})
    Optional<Trip> findWithMembersById(Long id);

    // select ... from trip t left join member m on m.trip_id = t.id where t.invite_code = ?
    @EntityGraph(attributePaths = "members")
    Optional<Trip> findByInviteCode(String inviteCode);

    // select id from trip where invite_code = ?
    @Query("select t.id from Trip t where t.inviteCode = :inviteCode")
    Optional<Long> findIdByInviteCode(@Param("inviteCode") String inviteCode);

    // 나가기·빼기·방 지우기를 한 줄로 세운다. 두 사람이 동시에 나가면 둘 다 "혼자가 아님"을 보고 빈 방이 되거나
    // 방장과 다음 방장이 같이 나가 방장 없는 방이 남을 수 있다. 그래서 같은 방은 차례로만
    // select ... from trip where id = ? for update
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trip t where t.id = :id")
    Optional<Trip> lockById(@Param("id") Long id);

    // 이 방에서 이어 만든 다음 여행 방(있으면 하나)
    // select ... from trip left join member where previous_trip_id = ?
    @EntityGraph(attributePaths = "members")
    Optional<Trip> findByPreviousTripId(Long previousTripId);

    // 방 목록에 인원·설문 수를 같이 보여 주려고 참여자까지 한 번에 읽는다
    // select ... from trip left join member where trip.id in (?, ?, ...)
    @EntityGraph(attributePaths = "members")
    List<Trip> findByIdIn(List<Long> ids);

    // 끝난 지 오래된 방 지우기(TripCleanup). 지울 때는 번호만 있으면 돼서 방 전체를 읽지 않는다
    @Query("select t.id from Trip t where coalesce(t.endDate, t.startDate) < :date")
    List<Long> findIdsByEndDateBefore(@Param("date") LocalDate date);

    // select count(*) from trip where coalesce(end_date, start_date) < ?   끝난 방 수(TripStats)
    @Query("select count(t) from Trip t where coalesce(t.endDate, t.startDate) < :date")
    long countByEndDateBefore(@Param("date") LocalDate date);

    // select count(*) from trip where previous_trip_id is not null   2탄 방 수(TripStats)
    long countByPreviousTripIdNotNull();
}
