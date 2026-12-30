package com.tripmate.service;

import com.tripmate.component.ShareText;
import com.tripmate.dto.TripDto;
import com.tripmate.entity.AppUser;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.Role;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.RoleRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class TripService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_GUESTS = 30;
    private static final int MAX_NAME_ONLY = 10;
    private static final int MAX_NAME = 20;
    // 한 사람이 방장인 진행 중 방(안 끝난 방). 친구 모임 몇 개면 넉넉하고, 같은 방을 끝없이 찍어 내는 것은 막는다
    private static final int MAX_OPEN_TRIPS = 20;
    private static final String INVITE_PITCH = " · 앱 설치 없이 1분이면 운전·총무까지 정해져요";
    private static final String DUO_INVITE = "둘이 가는 여행 · 앱 설치 없이 링크만 누르면 들어와요";
    // 초대 화면과 카톡 미리보기에 쓰는 여행지 사진 이름. 방 머리 사진과 같아서 받은 친구가 "우리 강릉 여행"을 바로 알아본다.
    // 지역 목록은 화면 common.js 의 REGION_PHOTO 와 같다. 사진은 static/img/region, 카톡 그림은 static/img/share/invite-지역.jpg
    private static final Map<String, String> PHOTO_BY_REGION = Map.ofEntries(
            Map.entry("가평", "gapyeong"), Map.entry("강릉", "gangneung"), Map.entry("양양", "yangyang"),
            Map.entry("속초", "sokcho"), Map.entry("춘천", "chuncheon"), Map.entry("태안", "taean"),
            Map.entry("부산", "busan"), Map.entry("경주", "gyeongju"), Map.entry("여수", "yeosu"),
            Map.entry("거제", "geoje"), Map.entry("전주", "jeonju"), Map.entry("제주", "jeju"));

    private final TripRepository tripRepository;
    private final MemberRepository memberRepository;
    private final RoleRepository roleRepository;
    private final AppUserRepository appUserRepository;
    private final ApplicationEventPublisher events;

    public TripService(TripRepository tripRepository, MemberRepository memberRepository, RoleRepository roleRepository,
                       AppUserRepository appUserRepository, ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.memberRepository = memberRepository;
        this.roleRepository = roleRepository;
        this.appUserRepository = appUserRepository;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public TripDto.Response find(Long tripId, Member me) {
        var trip = findTrip(tripId);
        var next = tripRepository.findByPreviousTripId(tripId).map(Trip::getId).orElse(null);
        return TripDto.Response.of(trip, me, next);
    }

    // 같은 멤버로 다음 여행. 계정 있는 참여자를 그대로 옮기고 방 규칙도 잇는다. 방장은 그대로이고 날짜는 다시 맞춘다.
    // 이미 누가 만들었으면 새로 만들지 않고 그 방으로 보낸다(그 사이 들어온 사람이면 그 방에 넣어 준다)
    @Transactional
    public TripDto.Next openNextTrip(Long tripId, AppUser user) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (user.isGuest()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "카카오로 시작하면 다음 여행을 열 수 있어요");
        return tripRepository.findByPreviousTripId(tripId)
                .map(next -> joinExistingNext(next, user))
                .orElseGet(() -> createNext(tripId, user));
    }

    // 참여한 방을 최근 것부터. 방 id 를 먼저 모은 뒤 참여자와 같이 한 번에 읽는다(방마다 따로 읽지 않게)
    @Transactional(readOnly = true)
    public List<TripDto.Summary> myTrips(AppUser user) {
        var ids = memberRepository.findTop50ByUserIdOrderByIdDesc(user.getId()).stream()
                .filter(m -> !m.isDeparted()).map(m -> m.getTrip().getId()).toList();
        return tripRepository.findByIdIn(ids).stream()
                .sorted(Comparator.comparingInt((Trip trip) -> ids.indexOf(trip.getId())))
                .map(t -> TripDto.Summary.of(t, user))
                .toList();
    }

    // 만든 사람이 방장이 되고, 기본 역할(총무·운전…)이 같이 생긴다. 손님은 못 만든다(방에는 다시 찾아올 주인이 있어야 한다)
    @Transactional
    public TripDto.Response create(AppUser user, TripDto.CreateRequest req) {
        if (user.isGuest()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "카카오로 시작하면 방을 만들 수 있어요");
        checkNewPeriod(req.startDate(), req.endDate());
        if (memberRepository.countOpenTripsHostedBy(user.getId(), LocalDate.now()) >= MAX_OPEN_TRIPS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "진행 중인 방은 " + MAX_OPEN_TRIPS + "개까지 만들 수 있어요. 안 쓰는 방을 삭제하고 다시 만들어 주세요");
        }
        var trip = new Trip(req.title(), req.destination(), req.startDate(), req.endDate());
        var me = trip.addMember(user, user.getNickname(), true);
        tripRepository.save(trip);
        roleRepository.saveAll(Role.defaultsFor(trip));
        return TripDto.Response.of(trip, me);
    }

    // 날짜 맞추기 판. 날짜별로 되는 사람 id 를 모은다(8명 × 많아야 60일이라 한 번 읽어 메모리에서 센다)
    @Transactional(readOnly = true)
    public TripDto.DatesBoard dates(Long tripId) {
        var members = findTrip(tripId).getAppMembers();
        var available = new TreeMap<LocalDate, List<Long>>();
        var responded = 0;
        for (var member : members) {
            if (!member.getAvailableDates().isEmpty()) responded++;
            for (var date : member.getAvailableDates()) {
                available.computeIfAbsent(date, k -> new ArrayList<>()).add(member.getId());
            }
        }
        return new TripDto.DatesBoard(members.size(), responded, available);
    }

    // 내 되는 날을 통째로 바꾼다. 지난 날과 1년 넘게 먼 날은 받지 않는다
    @Transactional
    public TripDto.DatesBoard saveDates(Long tripId, Long memberId, TripDto.DatesRequest req) {
        var today = LocalDate.now();
        if (req.dates().stream().anyMatch(d -> d.isBefore(today) || d.isAfter(today.plusYears(1)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "오늘부터 1년 안의 날만 고를 수 있어요");
        }
        var member = memberRepository.findByIdAndTripId(memberId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        member.changeAvailableDates(req.dates());
        events.publishEvent(new TripChanged(tripId, TripChanged.DATES));
        if (!req.dates().isEmpty()) events.publishEvent(new TodoDone(tripId, memberId, Nudge.Kind.DATES));
        return dates(tripId);
    }

    // 방장이 후보 하나를 골라 방 날짜로 정한다. 모두의 방 머리(날짜)가 바뀐다
    @Transactional
    public TripDto.Response updatePeriod(Long tripId, Member host, TripDto.PeriodRequest req) {
        checkPeriod(req.startDate(), req.endDate());
        var trip = findTrip(tripId);
        // 안 끝난 방을 지난 날짜로 옮기면 진행 중인 방 수에서 빠져 방을 끝없이 만들 수 있다. 이미 다녀온 방은 고쳐도 된다
        var over = trip.getEndDate() != null && trip.getEndDate().isBefore(LocalDate.now());
        if (!over) checkNotPast(req.endDate());
        trip.updatePeriod(req.startDate(), req.endDate());
        events.publishEvent(new TodoDone(tripId, null, Nudge.Kind.DATES));
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    // 방 지우기(방장). 각 기능이 자기 표를 지운 뒤(TripDeleting) 방과 참여자를 지운다. 되돌릴 수 없다
    @Transactional
    public void delete(Long tripId) {
        var trip = tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        events.publishEvent(new TripDeleting(tripId));
        // 각 기능이 지운 것(참여자를 가리키는 행)을 먼저 내보낸 뒤 참여자·방을 지운다(외래 키 차례)
        memberRepository.flush();
        tripRepository.delete(trip);
        events.publishEvent(new TripChanged(tripId, TripChanged.DELETED));
    }

    // 방 이름·지역 고치기. 바뀌면 모두의 방 머리·사진(지역)이 다시 그려진다
    @Transactional
    public TripDto.Response rename(Long tripId, Member host, TripDto.RenameRequest req) {
        var trip = findTrip(tripId);
        trip.rename(req.title(), req.destination());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    // 방장 넘기기. 방장이 바쁘거나 다른 사람이 총대를 메기로 했을 때
    @Transactional
    public TripDto.Response handOver(Long tripId, Member host, Long memberId) {
        // 넘기는 사이 받을 사람이 나가면 방장 없는 방이 되니 나가기와 한 줄로 세운다
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var from = memberOf(trip, host.getId());
        var to = memberOf(trip, memberId);
        if (from == to) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미 방장이에요");
        if (to.isNameOnly()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이름만 넣은 사람은 방장이 될 수 없어요");
        if (to.isGuest()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "손님은 방장이 될 수 없어요. 카카오로 로그인한 사람에게 넘겨 주세요");
        }
        trip.handOver(from, to);
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        return TripDto.Response.of(trip, from);
    }

    // 방·침대 자리 뽑기. 서버에서 섞어야(SecureRandom) 화면을 고쳐 원하는 자리를 고를 수 없다. 사람 수를 방 수로 고르게 나눈다
    @Transactional
    public TripDto.Response drawRooms(Long tripId, Member me, int rooms) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var ids = new ArrayList<>(trip.getMembers().stream().map(Member::getId).toList());
        if (ids.size() < 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "두 명부터 뽑을 수 있어요");
        Collections.shuffle(ids, RANDOM);
        var count = Math.min(rooms, ids.size());
        var result = new ArrayList<List<Long>>();
        for (var i = 0; i < count; i++) result.add(new ArrayList<>());
        for (var i = 0; i < ids.size(); i++) result.get(i % count).add(ids.get(i));
        trip.drawRooms(result, me.getName());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, me);
    }

    // 당번 한 명 뽑기. 바로 앞에 걸린 사람은 빼서 두 번 잇달아 걸리지 않는다. 오늘 아직 안 왔거나 먼저 간 사람도 뺀다
    @Transactional
    public TripDto.Response drawDuty(Long tripId, Member me, String duty) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var today = LocalDate.now();
        var here = trip.getMembers().stream().filter(member -> !member.isAwayOn(today)).toList();
        var candidates = here.stream().filter(member -> !member.getId().equals(trip.getDutyMemberId())).toList();
        if (here.size() < 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "두 명부터 뽑을 수 있어요");
        trip.drawDuty(duty.strip(), candidates.get(RANDOM.nextInt(candidates.size())), me.getName());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, me);
    }

    // 모일 시간·장소. 방장이 적으면 모두의 방 머리(D-day 줄)에 뜬다
    @Transactional
    public TripDto.Response updateMeet(Long tripId, Member host, TripDto.Meet meet) {
        var trip = findTrip(tripId);
        trip.updateMeet(meet.time(), meet.place());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    // 때맞춰 카톡 보내기를 켜고 끈다. 다른 사람 화면에는 바뀌는 것이 없어 알리지 않는다
    @Transactional
    public TripDto.Response updateAutoTalk(Long tripId, Member host, boolean on) {
        var trip = findTrip(tripId);
        var me = memberOf(trip, host.getId());
        me.changeAutoTalk(on);
        return TripDto.Response.of(trip, me);
    }

    @Transactional
    public TripDto.Response updateSolo(Long tripId, Member host, boolean on) {
        var trip = findTrip(tripId);
        trip.changeSolo(on);
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    @Transactional
    public TripDto.Response updateDuo(Long tripId, Member host, boolean on) {
        var trip = findTrip(tripId);
        trip.changeDuo(on);
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    // 방장이 방 규칙을 바꾸면 모두의 화면(개요·역할 보드의 교통비·결과 글)이 다시 읽는다
    @Transactional
    public TripDto.Response updateRules(Long tripId, Member host, TripDto.Rules rules) {
        var trip = findTrip(tripId);
        trip.updateRules(rules.driverPaysFuel(), rules.refundNoShow(), rules.drinksSeparate());
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return TripDto.Response.of(trip, host);
    }

    // 나가기(본인)·빼기(방장). 그 사람의 설문·역할·숙소 표·장보기 맡은 것은 각 기능이 지우고(MemberLeaving), 올린 숙소는 남긴다.
    // 그래야 숙소·교통비·장보기 1인 금액이 남은 사람 수로 다시 나뉜다. 여행을 떠난 뒤면 그때까지 쓴 돈의 몫은 남는다
    // (SettleService.keepSharers). 혼자 남은 방은 나갈 수 없다
    @Transactional
    public void leave(Long tripId, Long memberId, boolean byHost) {
        // 같은 방 나가기를 한 줄로 세운다(TripRepository.lockById)
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var member = memberOf(trip, memberId);
        if (!member.isNameOnly() && trip.getAppMembers().size() == 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "혼자 남은 방은 나갈 수 없어요");
        }
        // 나가기 전에 표시한다. 몫을 남길지가 이것으로 갈린다(Member.isShareKept)
        if (byHost) member.markKicked();
        departAndTell(trip, member);
        if (byHost) events.publishEvent(new MemberKicked(tripId));
    }

    // 나가기와 탈퇴가 같이 쓴다. 방장이 나가면 Trip.departMember 가 남은 사람에게 방장을 넘긴다
    private void departAndTell(Trip trip, Member member) {
        events.publishEvent(new MemberLeaving(trip.getId(), member.getId()));
        trip.departMember(member);
        events.publishEvent(new MemberLeft(trip.getId()));
        events.publishEvent(new TripChanged(trip.getId(), TripChanged.MEMBERS));
    }

    // 탈퇴할 때 그 사람이 있던 방을 정리한다(AuthService.withdraw).
    // 혼자 있던 방은 지우고, 아니면 나가기와 같게 설문·표·맡은 것을 지운다.
    // 정산에 이름이 남아야 다른 사람 셈이 안 깨져서 자리(이름)는 두고 계정 연결만 끊는다
    @Transactional
    public void leaveAllTrips(AppUser user) {
        for (var member : memberRepository.findByUserId(user.getId())) {
            var trip = tripRepository.lockById(member.getTrip().getId()).orElseThrow();
            if (!member.isDeparted() && trip.getAppMembers().size() == 1) {
                delete(trip.getId());
                continue;
            }
            if (!member.isDeparted()) departAndTell(trip, member);
            member.reassign(null);
        }
        memberRepository.flush();
    }

    // 술 마시나 바꾸기. 장보기 술 양과 정산(규칙 "술값은 마신 사람만")이 다시 센다
    @Transactional
    public TripDto.Response updateDrinks(Long tripId, Member me, Long memberId, boolean drinks) {
        var trip = findTrip(tripId);
        memberOf(trip, memberId).changeDrinks(drinks);
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        return TripDto.Response.of(trip, me);
    }

    // 늦게 오는·일찍 가는 날. 여행 날짜 안에서만 받는다. 정산(SettleService)이 그 밖의 날 쓴 돈을 기본으로 안 나눈다
    @Transactional
    public TripDto.Response updateDays(Long tripId, Member me, Long memberId, TripDto.DaysRequest req) {
        var trip = findTrip(tripId);
        var arrive = req.arriveOn();
        var leave = req.leaveOn();
        if (trip.getStartDate() == null && (arrive != null || leave != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "여행 날짜를 먼저 정해 주세요");
        }
        if (outsideTrip(trip, arrive) || outsideTrip(trip, leave)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "여행 날짜 안에서 골라 주세요");
        }
        if (arrive != null && leave != null && leave.isBefore(arrive)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가는 날이 오는 날보다 앞이에요");
        }
        memberOf(trip, memberId).changeDays(arrive, leave);
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        return TripDto.Response.of(trip, me);
    }

    private static boolean outsideTrip(Trip trip, LocalDate day) {
        return day != null && (day.isBefore(trip.getStartDate()) || day.isAfter(trip.getEndDate()));
    }

    // 같은 사람이 다른 브라우저(카톡 안 브라우저 → 크롬)로 다시 들어오면 새 손님 자리 "민지(2)"가 생긴다.
    // 방장이 "같은 사람"이라고 누르면 새 자리의 계정을 원래 자리로 옮기고 새 자리는 나감 처리한다.
    // 남인 척 막기: 방장만, 새 자리와 원래 자리가 둘 다 손님일 때만(카카오 계정 자리는 카카오로 로그인하면 돼서 옮기지 않는다)
    @Transactional
    public TripDto.Response mergeMember(Long tripId, Member me, Long copyId, Long intoId) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var copy = memberOf(trip, copyId);
        var original = memberOf(trip, intoId);
        var originalHasNoAccount = original.isGuest() || original.isNameOnly();
        if (copy == original || copy.isHost() || !copy.isGuest() || !originalHasNoAccount) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "합칠 수 없는 자리예요");
        }
        var account = copy.getUser();
        events.publishEvent(new MembersMerging(tripId, copy, original));
        copy.markMerged();
        events.publishEvent(new MemberLeaving(tripId, copyId));
        trip.departMember(copy);
        // (방, 계정)이 한 행이라 새 자리에서 계정을 먼저 떼고 DB 에 내린 뒤 원래 자리에 붙인다
        copy.reassign(null);
        memberRepository.flush();
        original.reassign(account);
        events.publishEvent(new MemberLeft(tripId));
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        return TripDto.Response.of(trip, me);
    }

    // 초대 링크 미리보기(og 태그). "몇 명 중 몇 명 했는지"를 넣는다. 친구가 이미 했다는 걸 보면 누를 마음이 생긴다.
    // 알고 둔 한계: 카톡은 같은 주소의 미리보기를 한동안 들고 있어서 숫자가 늦게 바뀐다. 초대 글을 다시 보낼 때 새로 읽힌다
    @Transactional(readOnly = true)
    public Optional<TripDto.InvitePreview> invitePreview(String inviteCode) {
        return tripRepository.findByInviteCode(inviteCode).map(trip -> {
            var members = trip.getAppMembers();
            var done = members.stream().filter(Member::isSurveyDone).count();
            // 이미 둘인 방에 이 링크로 들어오면 셋이 되어 설문을 묻는다
            var surveyNeeded = !trip.isDuo() || trip.getMembers().size() > 1;
            var joinedLine = done > 0
                    ? members.size() + "명 중 " + done + "명이 벌써 설문했어요" + INVITE_PITCH
                    : "지금 " + members.size() + "명 들어와 있어요" + INVITE_PITCH;
            var title = "'" + ShareText.cardTitle(trip.getTitle()) + "' 여행에 초대받았어요";
            var description = surveyNeeded ? joinedLine : DUO_INVITE;
            var photo = photoName(trip.getDestination(), trip.getStartDate());
            if (photo == null) {
                return new TripDto.InvitePreview(title, description, "/img/share/invite.jpg", "/img/photo/sea.jpg",
                        surveyNeeded);
            }
            return new TripDto.InvitePreview(title, description, "/img/share/invite-" + photo + ".jpg",
                    "/img/region/" + photo + ".jpg", surveyNeeded);
        });
    }

    // 지역 사진이 있으면 그것, 없으면 출발 달의 철 사진. 여름이거나 날짜가 없으면 null(바다). 방 머리 사진 고르는 차례와 같다
    private String photoName(String destination, LocalDate startDate) {
        var region = PHOTO_BY_REGION.get(destination);
        if (region != null || startDate == null) return region;
        int month = startDate.getMonthValue();
        if (month == 12 || month <= 2) return "winter";
        if (month <= 5) return "spring";
        return month >= 9 ? "autumn" : null;
    }

    // 손님 참여 전에 방이 있는지, 손님 상한을 넘지 않는지 먼저 본다. 계정을 만든 뒤에 막히면 빈 손님 계정이 남는다.
    // 방장의 계정 번호를 돌려준다(GuestService 가 방장마다 손님 수를 센다)
    @Transactional(readOnly = true)
    public Long checkGuestRoom(String inviteCode) {
        var trip = tripRepository.findByInviteCode(inviteCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (trip.getMembers().stream().filter(Member::isGuest).count() >= MAX_GUESTS) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "이 방은 손님이 너무 많아요. 카카오로 들어와 주세요");
        }
        return trip.getMembers().stream().filter(Member::isHost).findFirst().orElseThrow().getUser().getId();
    }

    // 손님이던 브라우저가 카카오로 로그인했다: 손님 참여 자리를 카카오 계정으로 옮긴다.
    // 그 방에 카카오 계정이 이미 있으면 손님 자리는 합쳐진 것으로 비운다(한 방에 한 사람 한 행).
    // 방장이 뺀 계정이면 되살리지 않는다. 손님으로 다시 들어온 뒤 로그인해서 돌아오지 못하게
    @EventListener
    @Transactional
    public void onGuestUpgraded(GuestUpgraded e) {
        var guest = appUserRepository.findByLoginId(e.guestLoginId()).orElse(null);
        var account = appUserRepository.findByLoginId(e.userLoginId()).orElse(null);
        if (guest == null || account == null || !guest.isGuest()) return;
        for (var guestMember : memberRepository.findByUserId(guest.getId())) {
            var trip = guestMember.getTrip();
            var existing = memberOf(trip.getEveryone(), account);
            if (existing == null) {
                guestMember.reassign(account);
                events.publishEvent(new TripChanged(trip.getId(), TripChanged.MEMBERS));
            } else if (!guestMember.isDeparted()) {
                if (existing.isDeparted() && !existing.isKicked()) existing.rejoin();
                events.publishEvent(new MembersMerging(trip.getId(), guestMember, existing));
                guestMember.markMerged();
                departAndTell(trip, guestMember);
            }
        }
    }

    // 초대 링크 새로 만들기(방장). 옛 링크는 404 가 된다
    @Transactional
    public String renewInviteCode(Long tripId) {
        var trip = findTrip(tripId);
        trip.renewInviteCode();
        events.publishEvent(new TripChanged(trip.getId(), TripChanged.TRIP));
        return trip.getInviteCode();
    }

    // 초대 링크를 두 번 눌러도 참여자는 한 번만 들어간다
    @Transactional
    public TripDto.Joined join(AppUser user, String inviteCode) {
        // 둘이 동시에 들어오면 같은 이름이 둘 생기거나 한 사람이 두 번 들어간다. 잠근 뒤 참여자를 읽는다
        var tripId = tripRepository.findIdByInviteCode(inviteCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        tripRepository.lockById(tripId);
        var trip = findTrip(tripId);
        // 나갔던 사람이 초대 링크로 다시 오면 그 행을 되살린다(방마다 한 사람 한 행)
        var before = memberOf(trip.getEveryone(), user);
        if (before == null) {
            trip.addMember(user, uniqueName(trip, user.getNickname()), false);
            events.publishEvent(new TripChanged(trip.getId(), TripChanged.MEMBERS));
        } else if (before.isKicked()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "방장이 이 방에서 내보냈어요. 방장에게 물어봐 주세요");
        } else if (before.isDeparted()) {
            before.rejoin();
            events.publishEvent(new TripChanged(trip.getId(), TripChanged.MEMBERS));
        }
        return new TripDto.Joined(trip.getId(), trip.isSurveyNeeded());
    }

    private TripDto.Next joinExistingNext(Trip next, AppUser user) {
        var myMember = memberOf(next.getEveryone(), user);
        // 새 방에서 방장이 뺀 사람은 지난 방 단추로 다시 못 들어온다. 스스로 나간 사람은 초대 링크처럼 되살린다
        if (myMember != null && myMember.isKicked()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "방장이 이 방에서 내보냈어요. 방장에게 물어봐 주세요");
        }
        if (myMember == null || myMember.isDeparted()) {
            if (myMember == null) next.addMember(user, uniqueName(next, user.getNickname()), false);
            else myMember.rejoin();
            events.publishEvent(new TripChanged(next.getId(), TripChanged.MEMBERS));
        }
        return new TripDto.Next(next.getId(), false, next.getMembers().size());
    }

    private TripDto.Next createNext(Long tripId, AppUser user) {
        var trip = findTrip(tripId);
        var me = memberOf(trip.getMembers(), user);
        if (me == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        // 다녀온 뒤에만. 2탄에서 바로 3탄, 4탄을 열어 친구들 "내 여행방"을 빈 방으로 채우지 못하게.
        // 알고 둔 한계: 방장이 날짜 고치기(updatePeriod)로 지난 날을 넣으면 바로 열린다. 다녀온 뒤 날짜를 바로잡는 일이 있어 막지 않았다
        if (trip.getEndDate() == null || !trip.getEndDate().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "다녀온 뒤에 다음 방을 열 수 있어요");
        }
        // 방장은 지난 방 방장 그대로. 누른 사람이 방장을 가져가 사람을 빼거나 방 이름을 바꾸지 못하게
        var host = trip.getMembers().stream().filter(Member::isHost).findFirst().orElse(me);
        var next = trip.nextTrip();
        next.addMember(host.getUser(), host.getName(), true);
        trip.getMembers().stream()
                .filter(m -> m != host)
                .forEach(m -> next.addMember(m.getUser(), m.getName(), false));
        tripRepository.save(next);
        roleRepository.saveAll(Role.defaultsFor(next));
        events.publishEvent(new TripChanged(tripId, TripChanged.TRIP));
        return new TripDto.Next(next.getId(), true, next.getMembers().size());
    }

    // 이름만 넣기(방장). 링크를 안 누르는 할머니·아이도 1인 금액에 들어간다. 설문·역할·날짜에서는 빠진다
    @Transactional
    public TripDto.Response addNameOnly(Long tripId, Member me, String name) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var trip = findTrip(tripId);
        var plain = name == null ? "" : name.strip();
        if (plain.isEmpty() || plain.length() > MAX_NAME) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이름을 " + MAX_NAME + "자 안으로 적어 주세요");
        }
        if (trip.getMembers().stream().filter(Member::isNameOnly).count() >= MAX_NAME_ONLY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "이름만 넣은 사람이 너무 많아요");
        }
        trip.addMember(null, uniqueName(trip, Member.cleanName(plain)), false);
        memberRepository.flush();
        events.publishEvent(new TripChanged(tripId, TripChanged.MEMBERS));
        return TripDto.Response.of(trip, me);
    }

    // 같은 이름이 이미 있으면 "민재(2)"처럼 붙인다. 손님이 남의 이름을 골라 그 사람인 척할 수 없게(새 자리로만 들어온다)
    // 띄어쓰기·괄호만 다른 "준호 (2)" 도 같은 이름으로 본다. 안 보면 남이 "준호(2)" 인 척 들어와 송금 줄에서 헷갈린다
    private static String uniqueName(Trip trip, String name) {
        var taken = trip.getMembers().stream()
                .map(each -> Member.plainName(each.getName()))
                .collect(Collectors.toSet());
        if (!taken.contains(Member.plainName(name))) return name;
        var number = 2;
        while (taken.contains(Member.plainName(name + number))) number++;
        return name + "(" + number + ")";
    }

    private Trip findTrip(Long tripId) {
        return tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 지금 방에 있는 사람 가운데서 찾는다. 나간 사람이나 다른 방 사람이면 404
    private static Member memberOf(Trip trip, Long memberId) {
        return trip.getMembers().stream().filter(m -> m.getId().equals(memberId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 이 계정의 자리. 없으면 null
    private static Member memberOf(List<Member> members, AppUser user) {
        return members.stream().filter(member -> member.belongsTo(user)).findFirst().orElse(null);
    }

    // 날짜는 나중에 정해도 되지만, 정하면 가는 날과 오는 날을 같이. 이미 끝난 여행은 새로 만들지 않는다
    // (끝난 방은 진행 중인 방 수에 안 들어서 지난 날짜로 방을 끝없이 만들 수 있다)
    private static void checkNewPeriod(LocalDate start, LocalDate end) {
        if (start == null && end == null) return;
        if (start == null || end == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "가는 날과 오는 날을 둘 다 골라 주세요");
        }
        checkPeriod(start, end);
        checkNotPast(end);
    }

    private static void checkNotPast(LocalDate end) {
        if (end.isBefore(LocalDate.now())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지난 날짜예요");
    }

    private static void checkPeriod(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "오는 날이 가는 날보다 앞이에요");
    }
}
