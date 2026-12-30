package com.tripmate.service;

import com.tripmate.dto.RoleDto;
import com.tripmate.dto.TravelDto;
import com.tripmate.entity.Assignment;
import com.tripmate.entity.Chore;
import com.tripmate.entity.Member;
import com.tripmate.entity.Role;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.SurveyAnswer;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AssignmentRepository;
import com.tripmate.repository.DuesRepository;
import com.tripmate.repository.ExpenseRepository;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RoleService {

    // 필수 역할의 첫 칸에만 얹는다. 설문 점수(한 자리)보다 훨씬 커서 사람이 모자라도 필수 역할이 먼저 찬다
    private static final int REQUIRED_BONUS = 100;
    // 기본 둘(예전 방은 여섯) + 방장이 더한 것. 추천은 (사람 + 정원 칸)^3 이라 끝없이 늘지 않게 막는다
    private static final int PEOPLE_PER_CAR = 5;
    private static final int MAX_ROLES = 12;
    // 혼자 답했을 때는 나눌 것이 없다. 두 번째 답부터 저절로 나눈다
    private static final int AUTO_MIN_ANSWERS = 2;
    // 점수가 같을 때만 지금 역할을 지키게, 점수를 100배로 키우고 지금 역할에 1을 얹는다.
    // 안 그러면 남이 답할 때마다 똑같이 맞는 역할끼리 자리를 바꾼다
    private static final int SCORE_SCALE = 100;
    private static final int KEEP_BONUS = 1;
    // 태워 갈 차와 모이는 곳이 운전자에 달려 있어, 차 있는 친구가 늦게 답해도 운전하던 사람은 지킨다.
    // 설문 점수 차이보다 크고 필수 역할 보너스보다 작아서, 총무가 비면 운전자도 총무로 옮길 수 있다
    private static final int KEEP_DRIVER_BONUS = 50 * SCORE_SCALE;
    // 차가 있고 걸리는 사정이 없는 사람의 운전 점수. 이보다 낮으면(피하고 싶음, 따로 출발) 더 맞는 사람이 올 때 놓아 준다
    private static final int GLAD_TO_DRIVE = 4;
    private static final List<String> EVEN_SHARE = List.of("한 사람에 하나씩");

    // 배정표의 칸 하나. 운전 2명이면 운전 칸이 둘이다. keepDriver 는 지금 운전하는 사람을 지킬 칸인지
    private record Seat(Role role, int bonus, boolean keepDriver) {
    }

    // 다시 나눌 때 지킬 것. 움직이지 않을 카드, 운전하던 사람을 지킬지, 총무를 새로 앉히지 않을지
    private record Keep(List<Assignment> fixed, boolean drivers, boolean noNewTreasurer) {
    }

    private final TripRepository tripRepository;
    private final MemberRepository memberRepository;
    private final RoleRepository roleRepository;
    private final AssignmentRepository assignmentRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final DuesRepository duesRepository;
    private final ExpenseRepository expenseRepository;
    private final CarService carService;
    private final ApplicationEventPublisher events;

    public RoleService(TripRepository tripRepository, MemberRepository memberRepository, RoleRepository roleRepository,
                       AssignmentRepository assignmentRepository, SurveyAnswerRepository surveyAnswerRepository,
                       DuesRepository duesRepository, ExpenseRepository expenseRepository, CarService carService,
                       ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.memberRepository = memberRepository;
        this.roleRepository = roleRepository;
        this.assignmentRepository = assignmentRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.duesRepository = duesRepository;
        this.expenseRepository = expenseRepository;
        this.carService = carService;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public RoleDto.Board board(Long tripId) {
        var surveys = surveyAnswerRepository.findByMemberTripId(tripId).stream()
                .filter(survey -> !survey.getMember().isDeparted()).toList();
        var wishes = surveys.stream().filter(survey -> survey.getWish() != null)
                .map(survey -> new RoleDto.WishView(survey.getMember().getId(), survey.getWish())).toList();
        // 나간 사람의 카드를 내주면 화면이 그 이름을 못 찾아 역할 화면이 모두에게 안 그려진다
        var cards = assignmentRepository.findByRoleTripIdOrderById(tripId).stream()
                .filter(card -> !card.getMember().isDeparted()).toList();
        return RoleDto.Board.of(roleRepository.findByTripIdOrderById(tripId), cards, wishes, noCar(tripId, surveys));
    }

    @Transactional
    public RoleDto.Board addRole(Long tripId, RoleDto.SaveRequest req) {
        var trip = lockTrip(tripId);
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
        lockTrip(tripId);
        requireHostAfterTrip(tripId, me);
        var member = findMember(tripId, memberId);
        var target = (req.roleId() == null) ? null : findRole(tripId, req.roleId());
        var current = assignmentRepository.findByMemberId(memberId);
        // 총무는 남의 이름으로 쓴 돈을 적고 지울 수 있다. 아무나 스스로 총무가 되면 정산을 흔들 수 있어 방장만 앉힌다.
        // 빼는 것도 방장만 한다. 다른 사람이 빼면 도로 앉힐 수가 없다
        var toTreasurer = target != null && target.getKind() == RoleKind.TREASURER;
        var fromTreasurer = current.filter(RoleService::isTreasurer).isPresent();
        if ((toTreasurer || fromTreasurer) && !me.isHost()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "총무는 방장만 바꿀 수 있어요");
        }

        if (!Objects.equals(versionOf(current.orElse(null)), req.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        seat(member, current.orElse(null), target);
        // version 이 올라간 값을 응답에 담으려면 먼저 DB 에 내보내야 한다
        assignmentRepository.flush();
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return board(tripId);
    }

    // 나와 그 사람의 역할을 맞바꾼다. 한쪽이 역할이 없으면 넘겨주거나 대신 맡는 것이 된다.
    // 총무는 지금 총무인 사람이나 방장이 눌렀을 때만 바뀐다(move 와 같은 까닭)
    @Transactional
    public RoleDto.Board swap(Long tripId, Member me, Long memberId, RoleDto.SwapRequest req) {
        lockTrip(tripId);
        requireHostAfterTrip(tripId, me);
        var other = findMember(tripId, memberId);
        var mine = assignmentRepository.findByMemberId(me.getId()).orElse(null);
        var theirs = assignmentRepository.findByMemberId(memberId).orElse(null);
        if (theirs != null && isTreasurer(theirs) && !me.isHost()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "총무는 지금 총무나 방장만 바꿀 수 있어요");
        }
        if (!Objects.equals(versionOf(mine), req.myVersion()) || !Objects.equals(versionOf(theirs), req.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        var myRole = mine == null ? null : mine.getRole();
        var theirRole = theirs == null ? null : theirs.getRole();
        seat(me, mine, theirRole);
        seat(other, theirs, myRole);
        assignmentRepository.flush();
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
        return board(tripId);
    }

    // 카드를 그 역할로 옮긴다. 역할이 null 이면 카드를 치운다
    private void seat(Member member, Assignment card, Role role) {
        if (role == null) {
            if (card != null) assignmentRepository.delete(card);
        } else if (card == null) {
            assignmentRepository.save(Assignment.placedByHand(member, role));
        } else {
            card.moveTo(role);
        }
    }

    private static Long versionOf(Assignment card) {
        return card == null ? null : card.getVersion();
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
        return new TravelDto.Plan(trip.getDestination(), carService.chosenStayTitle(tripId),
                trip.getMembers().size(), cars, riders);
    }

    // 방을 지우면 역할 카드와 역할 칸도 지운다(카드가 칸을 가리켜 카드부터)
    @EventListener
    public void onTripDeleting(TripDeleting e) {
        assignmentRepository.deleteAll(assignmentRepository.findByRoleTripIdOrderById(e.tripId()));
        roleRepository.deleteAll(roleRepository.findByTripIdOrderById(e.tripId()));
    }

    // 방을 나간 사람의 역할 카드. 빈자리는 아래 onMemberLeft 가 남은 사람으로 다시 맞춘다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        assignmentRepository.findByMemberId(e.memberId()).ifPresent(assignmentRepository::delete);
    }

    @EventListener
    public void onMemberLeft(MemberLeft e) {
        arrange(e.tripId());
    }

    // 설문을 처음 낸 사람이 생기거나 누가 나가면, 방장이 누르지 않아도 지금까지 답한 사람끼리 다시 나눈다.
    // 다 답할 때까지 기다리면 한 명만 안 해도 아무도 역할을 못 받는다. 손으로 옮긴 카드는 그 뜻을 지키고 나머지만 맞춘다
    @Transactional
    public void arrange(Long tripId) {
        lockTrip(tripId);
        var trip = findTrip(tripId);
        if (isOver(trip)) return;
        var cards = assignmentRepository.findByRoleTripIdOrderById(tripId);
        var hasCard = memberIds(cards);
        var members = trip.getAppMembers().stream()
                .filter(member -> member.isSurveyDone() || hasCard.contains(member.getId())).toList();
        if (members.stream().filter(Member::isSurveyDone).count() < AUTO_MIN_ANSWERS) return;

        var moneyStarted = isMoneyStarted(tripId);
        var fixed = cards.stream().filter(card -> card.isByHand() || (moneyStarted && isTreasurer(card)));
        place(tripId, members, cards, new Keep(fixed.toList(), true, moneyStarted));
    }

    // 답을 고친 뒤. "차 못 가져가요"로 바꾼 사람이 운전에 남지 않게 다시 맞춘다. 방장이 모두 빼 둔 방은 그대로 둔다.
    // 총무는 남의 이름으로 쓴 돈을 적을 수 있어, 남이 답을 고쳐서 그 자리를 가져가지 못한다
    @Transactional
    public void arrangeAfterEdit(Long tripId, Long memberId) {
        lockTrip(tripId);
        var trip = findTrip(tripId);
        if (isOver(trip)) return;
        var cards = assignmentRepository.findByRoleTripIdOrderById(tripId);
        if (cards.isEmpty()) return;
        var hasCard = memberIds(cards);
        var members = trip.getAppMembers().stream()
                .filter(member -> member.isSurveyDone() || hasCard.contains(member.getId())).toList();

        var moneyStarted = isMoneyStarted(tripId);
        var fixed = cards.stream().filter(card -> card.isByHand()
                || (isTreasurer(card) && (moneyStarted || !card.getMember().getId().equals(memberId))));
        // 방장이 총무를 빼 둔 방에서 답을 다시 내는 것만으로 총무가 되지 않게
        var noTreasurer = cards.stream().noneMatch(RoleService::isTreasurer);
        place(tripId, members, cards, new Keep(fixed.toList(), true, moneyStarted || noTreasurer));
    }

    // 다녀온 뒤에 운전이 바뀌면 끝난 기름값 정산이 달라진다
    private static boolean isOver(Trip trip) {
        return trip.getEndDate() != null && trip.getEndDate().isBefore(LocalDate.now());
    }

    // 다녀온 뒤에는 방장만 역할을 바꾼다. 운전을 남에게 넘겨 기름값 몫을 옮기지 못하게.
    // 방 비서도 눌러 봐야 403 인 단추를 띄우지 않으려고 먼저 부른다(AssistantActions)
    void requireHostAfterTrip(Long tripId, Member me) {
        if (!me.isHost() && isOver(findTrip(tripId))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "다녀온 뒤에는 방장만 바꿀 수 있어요");
        }
    }

    // 회비를 걷거나 쓴 돈을 적기 시작했으면 총무를 저절로 바꾸거나 앉히지 않는다. 돈을 받은 사람이 총무에서 빠지면 안 되고,
    // 설문만 내고 총무가 되어 남이 적은 돈을 지울 수 있으면 안 된다
    private boolean isMoneyStarted(Long tripId) {
        return duesRepository.findByTripId(tripId).isPresent() || expenseRepository.countByTripId(tripId) > 0;
    }

    private static boolean isTreasurer(Assignment card) {
        return card.getRole().getKind() == RoleKind.TREASURER;
    }

    // 방장이 누르는 "다시 추천받기". 손으로 옮긴 배정까지 지우고 설문 전인 사람도 넣어 처음부터 다시 짠다
    @Transactional
    public RoleDto.Board recommend(Long tripId) {
        lockTrip(tripId);
        var cards = assignmentRepository.findByRoleTripIdOrderById(tripId);
        place(tripId, findTrip(tripId).getAppMembers(), cards, new Keep(List.of(), false, false));
        return board(tripId);
    }

    // keep.fixed 는 그대로 두고 나머지 사람을 남은 칸에 앉힌다. 점수 규칙은 RoleScorer, 배정은 HungarianAssigner
    private void place(Long tripId, List<Member> members, List<Assignment> cards, Keep keep) {
        var fixedIds = memberIds(keep.fixed());
        var free = members.stream().filter(member -> !fixedIds.contains(member.getId())).toList();
        var roles = roleRepository.findByTripIdOrderById(tripId);
        var surveys = surveysByMember(tripId);
        var cardByMember = cards.stream()
                .collect(Collectors.toMap(card -> card.getMember().getId(), Function.identity()));

        // 셋이 가는데 차 있는 둘을 다 운전에 앉히면 기름값이 두 배가 된다. 필요한 차만큼만 앉히고 이미 운전하는 사람은 둔다
        var carsNeeded = (findTrip(tripId).getMembers().size() + PEOPLE_PER_CAR - 1) / PEOPLE_PER_CAR;
        var driving = cards.stream().filter(card -> card.getRole().getKind() == RoleKind.DRIVER).count();
        var maxDrivers = keep.drivers() ? Math.max(carsNeeded, (int) driving) : carsNeeded;
        var noTreasurer = keep.noNewTreasurer() || isTreasurerLeftToHost(free, surveys);
        var seats = openSeats(roles, keep, maxDrivers, noTreasurer);
        var picked = pickRoles(free, seats, surveys, cardByMember);

        for (var member : free) {
            var role = picked.get(member.getId());
            var card = cardByMember.get(member.getId());
            if (role == null) {
                if (card != null) assignmentRepository.delete(card);
                continue;
            }
            var reasons = RoleScorer.score(surveys.get(member.getId()), role.getKind()).reasons();
            if (reasons.isEmpty()) reasons = EVEN_SHARE;   // 까닭이 빈 카드는 "왜 나야?"가 남는다
            if (card == null) assignmentRepository.save(new Assignment(member, role, reasons));
            else card.recommend(role, reasons);
        }
        // 고친 카드의 version 을 보드에 담으려면 먼저 DB 에 내보내야 한다
        assignmentRepository.flush();
        events.publishEvent(new TripChanged(tripId, TripChanged.ROLES));
    }

    // 사람 × 칸 점수표를 만들어 푼다. 자리를 못 받은 사람은 결과에 없다
    private static Map<Long, Role> pickRoles(List<Member> free, List<Seat> seats, Map<Long, SurveyAnswer> surveys,
            Map<Long, Assignment> cardByMember) {
        var table = new int[free.size()][seats.size()];
        for (var i = 0; i < free.size(); i++) {
            var memberId = free.get(i).getId();
            var card = cardByMember.get(memberId);
            for (var j = 0; j < seats.size(); j++) {
                var seat = seats.get(j);
                var score = RoleScorer.score(surveys.get(memberId), seat.role().getKind()).value();
                // 손님은 링크만 알면 누구나 된다. 남의 돈도 적고 지우는 총무는 방장이 직접 앉힐 때만 맡는다
                var isGuestTreasurer = free.get(i).isGuest() && seat.role().getKind() == RoleKind.TREASURER;
                if (isGuestTreasurer) score = RoleScorer.FORBIDDEN;
                table[i][j] = (score + seat.bonus()) * SCORE_SCALE;
                if (card == null || card.getRole() != seat.role()) continue;
                table[i][j] += (seat.keepDriver() && score >= GLAD_TO_DRIVE) ? KEEP_DRIVER_BONUS : KEEP_BONUS;
            }
        }
        var picks = HungarianAssigner.assign(table);
        var picked = new HashMap<Long, Role>();
        for (var i = 0; i < free.size(); i++) {
            if (picks[i] >= 0) picked.put(free.get(i).getId(), seats.get(picks[i]).role());
        }
        return picked;
    }

    // 손님을 총무로 저절로 안 앉힌다고(pickRoles) 돈 관리는 쉬겠다던 사람을 대신 앉히지 않는다. 비워 두면 방장이 고른다.
    // 손님이 없는 방은 고를 사람이 그 사람들뿐이라 "맡을 사람이 모자라서"로 앉힌다
    private static boolean isTreasurerLeftToHost(List<Member> free, Map<Long, SurveyAnswer> surveys) {
        return free.stream().anyMatch(Member::isGuest)
                && free.stream().filter(member -> !member.isGuest())
                .map(member -> surveys.get(member.getId()))
                .allMatch(survey -> survey != null && survey.getAvoid().contains(Chore.MONEY));
    }

    // 역할마다 남은 정원만큼 칸을 펼친다. 필수 역할은 첫 칸에만 보너스를 얹어 한 명은 먼저 차게 한다
    private static List<Seat> openSeats(List<Role> roles, Keep keep, int maxDrivers, boolean noTreasurer) {
        var seats = new ArrayList<Seat>();
        for (var role : roles) {
            if (noTreasurer && role.getKind() == RoleKind.TREASURER) continue;
            var taken = (int) keep.fixed().stream().filter(card -> card.getRole() == role).count();
            var isDriver = role.getKind() == RoleKind.DRIVER;
            var capacity = isDriver ? Math.min(role.getCapacity(), maxDrivers) : role.getCapacity();
            for (var number = taken; number < capacity; number++) {
                var bonus = (role.isRequired() && number == 0) ? REQUIRED_BONUS : 0;
                seats.add(new Seat(role, bonus, keep.drivers() && isDriver));
            }
        }
        return seats;
    }

    private static Set<Long> memberIds(List<Assignment> cards) {
        return cards.stream().map(card -> card.getMember().getId()).collect(Collectors.toSet());
    }

    // 둘이 동시에 설문을 내거나 그사이 카드를 옮기면 같은 사람 카드가 두 장 생기거나 어긋난다. 같은 방은 차례로만
    private Trip lockTrip(Long tripId) {
        return tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static List<String> strip(List<String> tasks) {
        return tasks.stream().map(String::strip).toList();
    }

    private Trip findTrip(Long tripId) {
        return tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 지금 방에 있는 사람만
    private Member findMember(Long tripId, Long memberId) {
        return memberRepository.findByIdAndTripId(memberId, tripId).filter(member -> !member.isDeparted())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Role findRole(Long tripId, Long roleId) {
        return roleRepository.findByIdAndTripId(roleId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 지금 있는 사람이 다 답했고 아무도 차가 없다
    private boolean noCar(Long tripId, List<SurveyAnswer> surveys) {
        var memberCount = findTrip(tripId).getAppMembers().size();
        return surveys.size() >= memberCount && surveys.stream().noneMatch(SurveyAnswer::isHasCar);
    }

    private Map<Long, SurveyAnswer> surveysByMember(Long tripId) {
        return surveyAnswerRepository.findByMemberTripId(tripId).stream()
                .collect(Collectors.toMap(s -> s.getMember().getId(), Function.identity()));
    }
}
