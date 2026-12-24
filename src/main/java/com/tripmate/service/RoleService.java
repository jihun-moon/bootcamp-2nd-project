package com.tripmate.service;

import com.tripmate.dto.RoleDto;
import com.tripmate.dto.TravelDto;
import com.tripmate.entity.Assignment;
import com.tripmate.entity.Member;
import com.tripmate.entity.Role;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.SurveyAnswer;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AssignmentRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.RoleRepository;
import com.tripmate.repository.SurveyAnswerRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RoleService {

    // 필수 역할의 첫 칸에만 얹는다. 설문 점수(한 자리)보다 훨씬 커서 사람이 모자라도 필수 역할이 먼저 찬다
    private static final int REQUIRED_BONUS = 100;
    // 기본 6개 + 방장이 더한 것. 추천은 (사람 + 정원 칸)^3 이라 끝없이 늘지 않게 막는다
    private static final int MAX_ROLES = 12;
    // 혼자 있는 방은 아직 부를 친구가 남아 저절로 추천하지 않는다
    private static final int AUTO_RECOMMEND_MIN_MEMBERS = 2;

    // 배정표의 칸 하나. 운전 2명이면 운전 칸이 둘이다. roleIndex 는 roles 목록 안 자리
    private record Slot(int roleIndex, int bonus) {
    }

    private final TripRepository tripRepository;
    private final MemberRepository memberRepository;
    private final RoleRepository roleRepository;
    private final AssignmentRepository assignmentRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final CarService carService;
    private final ApplicationEventPublisher events;

    public RoleService(TripRepository tripRepository, MemberRepository memberRepository, RoleRepository roleRepository,
                       AssignmentRepository assignmentRepository, SurveyAnswerRepository surveyAnswerRepository,
                       CarService carService, ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.memberRepository = memberRepository;
        this.roleRepository = roleRepository;
        this.assignmentRepository = assignmentRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.carService = carService;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public RoleDto.Board board(Long tripId) {
        return RoleDto.Board.of(roleRepository.findByTripIdOrderById(tripId),
                assignmentRepository.findByRoleTripIdOrderById(tripId), noCar(tripId));
    }

    @Transactional
    public RoleDto.Board addRole(Long tripId, RoleDto.SaveRequest req) {
        var trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (roleRepository.countByTripId(tripId) >= MAX_ROLES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "역할은 " + MAX_ROLES + "개까지 둘 수 있어요");
        }
        roleRepository.save(new Role(trip, req.title().strip(), req.required(), req.capacity(), strip(req.tasks())));
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return board(tripId);
    }

    // 정원을 지금 인원보다 줄여도 배정은 그대로 둔다. 손으로 옮길 때처럼 "3/2"로 보이고 사람이 고른다
    @Transactional
    public RoleDto.Board updateRole(Long tripId, Long roleId, RoleDto.SaveRequest req) {
        var role = findRole(tripId, roleId);
        role.update(req.title().strip(), req.required(), req.capacity(), strip(req.tasks()));
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return board(tripId);
    }

    // 그 역할에 있던 사람은 미배정으로 돌아간다
    @Transactional
    public void deleteRole(Long tripId, Long roleId) {
        var role = findRole(tripId, roleId);
        assignmentRepository.deleteByRoleId(role.getId());
        roleRepository.delete(role);
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
    }

    // 화면이 본 version 과 지금 version 이 다르면 그 사이 누가 옮긴 것이라 409 로 막는다
    @Transactional
    public RoleDto.Board move(Long tripId, Member me, Long memberId, RoleDto.MoveRequest req) {
        var member = memberRepository.findByIdAndTripId(memberId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var target = (req.roleId() == null) ? null : findRole(tripId, req.roleId());
        // 총무는 남의 이름으로 쓴 돈을 적고 지울 수 있다. 아무나 스스로 총무가 되면 정산을 흔들 수 있어 방장만 앉힌다
        if (target != null && target.getKind() == RoleKind.TREASURER && !me.isHost()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "총무는 방장만 정할 수 있어요");
        }
        var current = assignmentRepository.findByMemberId(memberId);

        if (!Objects.equals(current.map(Assignment::getVersion).orElse(null), req.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (target == null) {
            current.ifPresent(assignmentRepository::delete);
        } else {
            current.ifPresentOrElse(assignment -> assignment.moveTo(target),
                    () -> assignmentRepository.save(Assignment.placedByHand(member, target)));
        }
        // version 이 올라간 값을 응답에 담으려면 먼저 DB 에 내보내야 한다
        assignmentRepository.flush();
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return board(tripId);
    }

    // 이동·회비 근거에 쓸 값만 꺼낸다. 길찾기는 몇 초 걸리니 그동안 DB 연결을 붙잡지 않게 여기서 트랜잭션을 끝낸다.
    // 손으로 옮겨 차 없는 사람이 운전 칸에 있을 수도 있어, 차를 가져가는 사람과 운전 칸에 든 사람을 같이 담는다
    @Transactional(readOnly = true)
    public TravelDto.Plan travelPlan(Long tripId) {
        var trip = findTrip(tripId);
        var seating = carService.seating(tripId);
        var drivers = seating.cars().keySet();
        var surveys = surveysByMember(tripId);

        var cars = new ArrayList<TravelDto.Car>();
        for (var member : trip.getMembers()) {
            var survey = surveys.get(member.getId());
            var driving = drivers.contains(member.getId());
            var hasCar = survey != null && survey.isHasCar();
            if (!driving && !hasCar) continue;
            var departure = (survey == null) ? null : survey.getDeparture();
            cars.add(new TravelDto.Car(member.getId(), member.getName(), departure, driving));
        }
        // 차마다 탄 사람(운전자 빼고). 운전 칸이 비었으면 빈 표
        var riders = new HashMap<Long, List<Long>>();
        for (var driver : drivers) riders.put(driver, seating.riders(driver));
        return new TravelDto.Plan(trip.getDestination(), trip.getMembers().size(), cars, riders);
    }

    // 방을 지우면 역할 카드와 역할 칸도 지운다(카드가 칸을 가리켜 카드부터)
    @EventListener
    public void onTripDeleting(TripDeleting e) {
        assignmentRepository.deleteAll(assignmentRepository.findByRoleTripIdOrderById(e.tripId()));
        roleRepository.deleteAll(roleRepository.findByTripIdOrderById(e.tripId()));
    }

    // 방을 나간 사람의 역할 카드. 빈자리는 보드에서 다시 추천하거나 손으로 채운다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        assignmentRepository.findByMemberId(e.memberId()).ifPresent(assignmentRepository::delete);
    }

    // 나간 사람이 마지막 설문 전 사람이었으면 이제 다 모인 것이라 자동 추천을 다시 본다
    @EventListener
    public void onMemberLeft(MemberLeft e) {
        recommendWhenAllDone(e.tripId());
    }

    // 마지막 사람이 설문을 끝내면 방장이 단추를 누르지 않아도 역할이 정해진다.
    // 먼저 끝낸 몇 명만 배정된 뒤 늦게 들어온 사람이 빈손이 되지 않게, 배정 없는 사람이 생기면 다시 짠다.
    // 다만 누가 카드를 손으로 옮겼으면 그 뜻을 지우지 않는다
    @Transactional
    public void recommendWhenAllDone(Long tripId) {
        var members = findTrip(tripId).getAppMembers();
        var allDone = members.size() >= AUTO_RECOMMEND_MIN_MEMBERS && members.stream().allMatch(Member::isSurveyDone);
        if (!allDone) return;

        var assignments = assignmentRepository.findByRoleTripIdOrderById(tripId);
        var someoneLeftOut = assignments.size() < members.size();
        var movedByHand = assignments.stream().anyMatch(Assignment::isByHand);
        if (assignments.isEmpty() || (someoneLeftOut && !movedByHand)) recommend(tripId);
    }

    // 손으로 옮긴 배정까지 지우고 설문으로 처음부터 다시 짠다. 점수 규칙은 RoleScorer, 배정은 HungarianAssigner
    @Transactional
    public RoleDto.Board recommend(Long tripId) {
        var members = findTrip(tripId).getAppMembers();
        var roles = roleRepository.findByTripIdOrderById(tripId);
        var surveys = surveysByMember(tripId);
        var slots = expandSlots(roles);

        var scores = new RoleScorer.Score[members.size()][roles.size()];
        var table = new int[members.size()][slots.size()];
        for (var i = 0; i < members.size(); i++) {
            var survey = surveys.get(members.get(i).getId());
            for (var roleIndex = 0; roleIndex < roles.size(); roleIndex++) {
                scores[i][roleIndex] = RoleScorer.score(survey, roles.get(roleIndex).getKind());
            }
            for (var j = 0; j < slots.size(); j++) {
                var slot = slots.get(j);
                table[i][j] = scores[i][slot.roleIndex()].value() + slot.bonus();
            }
        }
        var picks = HungarianAssigner.assign(table);

        // member 유일 제약이라 지운 것을 먼저 DB 에 내보내야 새로 넣을 수 있다
        assignmentRepository.deleteAll(assignmentRepository.findByRoleTripIdOrderById(tripId));
        assignmentRepository.flush();

        var created = new ArrayList<Assignment>();
        for (var i = 0; i < members.size(); i++) {
            if (picks[i] < 0) continue;   // 미배정
            var roleIndex = slots.get(picks[i]).roleIndex();
            created.add(new Assignment(members.get(i), roles.get(roleIndex), scores[i][roleIndex].reasons()));
        }
        assignmentRepository.saveAll(created);
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return RoleDto.Board.of(roles, created, noCar(tripId));
    }

    private static List<String> strip(List<String> tasks) {
        return tasks.stream().map(String::strip).toList();
    }

    // 역할마다 capacity 만큼 칸을 펼친다. 필수 역할은 첫 칸에만 보너스를 얹어 한 명은 먼저 차게 한다
    private static List<Slot> expandSlots(List<Role> roles) {
        var slots = new ArrayList<Slot>();
        for (var roleIndex = 0; roleIndex < roles.size(); roleIndex++) {
            var role = roles.get(roleIndex);
            for (var seat = 0; seat < role.getCapacity(); seat++) {
                slots.add(new Slot(roleIndex, (role.isRequired() && seat == 0) ? REQUIRED_BONUS : 0));
            }
        }
        return slots;
    }

    private Trip findTrip(Long tripId) {
        return tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Role findRole(Long tripId, Long roleId) {
        return roleRepository.findByIdAndTripId(roleId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 지금 있는 사람이 다 답했고 아무도 차가 없다
    private boolean noCar(Long tripId) {
        var surveys = surveyAnswerRepository.findByMemberTripId(tripId).stream()
                .filter(survey -> !survey.getMember().isDeparted()).toList();
        var memberCount = findTrip(tripId).getAppMembers().size();
        return surveys.size() >= memberCount && surveys.stream().noneMatch(SurveyAnswer::isHasCar);
    }

    private Map<Long, SurveyAnswer> surveysByMember(Long tripId) {
        return surveyAnswerRepository.findByMemberTripId(tripId).stream()
                .collect(Collectors.toMap(s -> s.getMember().getId(), Function.identity()));
    }
}
