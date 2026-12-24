package com.tripmate.repository;

import com.tripmate.entity.SurveyAnswer;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SurveyAnswerRepository extends JpaRepository<SurveyAnswer, Long> {

    // select ... from survey_answer where member_id = ?
    Optional<SurveyAnswer> findByMemberId(Long memberId);

    // 지난 방(2탄이면 1탄)에서 같은 계정이 낸 설문
    // select ... from survey_answer s join member m on s.member_id = m.id where m.trip_id = ? and m.user_id = ?
    Optional<SurveyAnswer> findByMemberTripIdAndMemberUserId(Long tripId, Long userId);

    // 매칭과 그룹 취향은 방 전체 설문을 한 번에 읽는다. avoid·preferences 를 따로 부르면 사람 수만큼 쿼리가 나간다
    // select ... from survey_answer s join member m on s.member_id = m.id where m.trip_id = ?
    @EntityGraph(attributePaths = {"member", "avoid", "want", "preferences"})
    List<SurveyAnswer> findByMemberTripId(Long tripId);
}
