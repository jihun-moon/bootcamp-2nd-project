package com.tripmate.service;

import com.tripmate.dto.SurveyDto;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Chore;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.StayType;
import com.tripmate.entity.SurveyAnswer;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.SurveyAnswerRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class SurveyService {

    private static final int MUST_SCORE = 5;
    private static final int SO_SO_SCORE = 3;   // 상관없음

    private final MemberRepository memberRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final TripRepository tripRepository;
    private final RoleService roleService;
    private final ApplicationEventPublisher events;

    public SurveyService(MemberRepository memberRepository, SurveyAnswerRepository surveyAnswerRepository,
                         TripRepository tripRepository, RoleService roleService, ApplicationEventPublisher events) {
        this.memberRepository = memberRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.tripRepository = tripRepository;
        this.roleService = roleService;
        this.events = events;
    }

    // 처음이면 새로 만들고, 다시 하면 그 한 장을 고쳐 쓴다.
    // 컨트롤러가 읽은 Member 는 이 트랜잭션 밖 것이라 고쳐도 저장되지 않아 id 로 받아 여기서 다시 읽는다
    @Transactional
    public SurveyDto.Response save(Long tripId, Long memberId, SurveyDto.Request req) {
        var member = memberRepository.findByIdAndTripId(memberId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var firstTime = !member.isSurveyDone();
        var survey = surveyAnswerRepository.findByMemberId(memberId)
                .orElseGet(() -> surveyAnswerRepository.save(new SurveyAnswer(member)));
        var avoid = (req.avoid() == null) ? Set.<Chore>of() : req.avoid();
        // 같은 일을 하고 싶다고도 피하고 싶다고도 하면 피하고 싶다는 쪽을 믿는다
        var want = EnumSet.noneOf(Chore.class);
        if (req.want() != null) want.addAll(req.want());
        want.removeAll(avoid);
        // 차가 없다면서 운전을 맡고 싶다는 답은 앞뒤가 안 맞는다. 화면은 안 묻지만 물어보기로도 들어온다
        if (!req.hasCar()) want.remove(Chore.DRIVING);
        var preferences = preferences(req);
        // 차가 없으면 출발 동네는 길찾기에 안 쓰니 남기지 않는다
        var departure = (req.hasCar() && req.departure() != null && !req.departure().isBlank())
                ? req.departure().strip() : null;
        var wish = (req.wish() == null || req.wish().isBlank()) ? null : req.wish().strip();
        survey.update(req.activity(), req.planning(), req.hasCar(), req.separateDeparture(),
                departure, req.mobilityLimited(), avoid, want, req.stayType(), preferences, wish);
        // 방 개요의 "설문 완료"가 바뀌니 같은 방 화면들에 알린다
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        events.publishEvent(new TodoDone(tripId, memberId, Nudge.Kind.SURVEY));
        if (firstTime) roleService.arrange(tripId);
        else roleService.arrangeAfterEdit(tripId, memberId);
        return SurveyDto.Response.of(survey, true);
    }

    // 독채는 숙소 조건에서 따로 묻지 않고 끌리는 숙소 답을 따른다. 후보 순위와 "독채 없음"이 이 점수를 쓴다
    private static Map<Amenity, Integer> preferences(SurveyDto.Request req) {
        var preferences = new EnumMap<Amenity, Integer>(Amenity.class);
        if (req.preferences() != null) preferences.putAll(req.preferences());
        if (req.stayType() != null) {
            preferences.put(Amenity.DETACHED, req.stayType() == StayType.PRIVATE_HOUSE ? MUST_SCORE : SO_SO_SCORE);
        }
        return preferences;
    }

    // 이동 제약과 출발 동네는 본인과 방장에게만 보인다
    @Transactional(readOnly = true)
    public SurveyDto.Response find(Long tripId, Member viewer, Long memberId) {
        memberRepository.findByIdAndTripId(memberId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var survey = surveyAnswerRepository.findByMemberId(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var showPrivate = viewer.getId().equals(memberId) || viewer.isHost();
        return SurveyDto.Response.of(survey, showPrivate);
    }

    // 2탄·3탄 방에서 지난 방에 낸 내 답. 같은 사람이 같은 설문을 처음부터 다시 고르지 않게 채워 둔다. 저장은 하지 않는다
    @Transactional(readOnly = true)
    public Optional<SurveyDto.Response> findLast(Long tripId, Member me) {
        var trip = tripRepository.findById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (trip.getPreviousTripId() == null) return Optional.empty();
        return surveyAnswerRepository.findByMemberTripIdAndMemberUserId(trip.getPreviousTripId(), me.getUser().getId())
                .map(survey -> SurveyDto.Response.of(survey, true));
    }

    // 방을 지우면 그 방 설문도 지운다
    @EventListener
    public void onTripDeleting(TripDeleting e) {
        surveyAnswerRepository.deleteAll(surveyAnswerRepository.findByMemberTripId(e.tripId()));
    }

    // 방을 나간 사람의 설문. 숙소 취향 평균과 역할 점수에서 빠진다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        surveyAnswerRepository.findByMemberId(e.memberId()).ifPresent(surveyAnswerRepository::delete);
    }
}
