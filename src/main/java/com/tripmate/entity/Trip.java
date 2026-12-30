package com.tripmate.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Entity
@DynamicUpdate // 바뀐 칸만 저장한다. 통째로 저장하면 같은 순간 친구가 고친 다른 칸을 옛 값으로 덮는다
public class Trip {

    // "가평 2박 3일" -> "가평 2박 3일 2탄", "… 2탄" -> "… 3탄". 다음 방 이름은 손으로 안 쓴다
    private static final Pattern SEQUEL = Pattern.compile("^(.*) (\\d{1,4})탄$");
    // 방 이름 칸 길이(TripDto.CreateRequest 의 @Size 와 같다)
    private static final int MAX_TITLE = 100;
    private static final int INVITE_CODE_LENGTH = 12;
    // 방 뽑기 결과를 글 한 줄로 둘 때의 꼴: 방 사이는 |, 방 안 사람 id 사이는 ,
    private static final String ROOM_SEPARATOR = "|";
    private static final String ID_SEPARATOR = ",";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 초대 링크에 id 를 그대로 쓰면 숫자만 바꿔 남의 방에 들어올 수 있어서 따로 둔다
    @Column(unique = true, nullable = false)
    private String inviteCode = newInviteCode();

    private String title;
    private String destination;
    private LocalDate startDate;
    private LocalDate endDate;

    // 방 규칙. 커뮤니티 글에서 가장 많이 싸운 세 가지를 출발 전에 정해 둔다. null 은 아직 안 정함
    private Boolean driverPaysFuel;  // 운전한 사람도 기름값을 같이 내나
    private Boolean refundNoShow;    // 전날 빠지면 예약금을 돌려주나
    private Boolean drinksSeparate;  // 술값은 마신 사람만 내나

    // 방장이 "혼자 가요"를 골랐다. 친구가 들어오면 여럿이 쓰는 방으로 돌아간다(isSolo)
    private Boolean solo;

    // 방장이 "둘이 가는 여행"을 골랐다. 역할을 나눌 것이 없어 설문을 묻지 않는다. 셋째가 들어오면 원래 방으로 돌아간다(isDuo)
    private Boolean duo;

    // 모일 시간·장소(출발일 기준). 커뮤니티 불편 "지각·늦은 출발". 방장이 한 번 적으면 D-day 줄에 뜬다
    private LocalTime meetTime;
    private String meetPlace;

    // 가는 길에 들를 마트. 어느 차가 들를지는 장보기 맡은 사람이 탄 차로 정해진다(CarService)
    @Column(length = 60)
    private String martName;
    // 이름을 안 적으면 끝의 한 글자 대문자를 못 나눠 martx 로 찾는다
    @Column(name = "mart_x")
    private Double martX;
    @Column(name = "mart_y")
    private Double martY;

    // 방·침대 자리 뽑기 결과. "1,2,3|4,5,6" 처럼 방마다 참여자 id. 누가 몇 번째로 뽑았는지도 남겨
    // 마음에 안 든다고 몰래 다시 뽑으면 다 보이게 한다(커뮤니티 불편 "침대 자리 다툼")
    private String roomDraw;
    private Integer roomDrawCount;
    private String roomDrawBy;

    // 여행 중 당번 뽑기(설거지, 고기 굽기 등). 마지막 한 번만 남긴다
    @Column(length = 20)
    private String dutyName;
    private Long dutyMemberId;
    private Integer dutyCount;
    @Column(length = 30)
    private String dutyBy;

    // 같은 멤버로 다음 여행을 만들면 지난 방 id 를 남긴다. 단톡방에서 두 사람이 같이 눌러도 다음 방이 하나만 생기게(unique)
    @Column(unique = true)
    private Long previousTripId;

    @OneToMany(mappedBy = "trip", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<Member> members = new ArrayList<>();

    protected Trip() {
    }

    public Trip(String title, String destination, LocalDate startDate, LocalDate endDate) {
        this.title = title;
        this.destination = destination;
        this.startDate = startDate;
        this.endDate = endDate;
    }

    // 이름 칸을 넘으면 앞을 잘라 끝의 "n탄"을 남긴다
    public static String sequelOf(String title) {
        var matcher = SEQUEL.matcher(title);
        var next = matcher.matches()
                ? matcher.group(1) + " " + (Integer.parseInt(matcher.group(2)) + 1) + "탄"
                : title + " 2탄";
        return next.length() <= MAX_TITLE ? next : next.substring(next.length() - MAX_TITLE);
    }

    // 다음 여행 방: 이름·지역·규칙은 잇고, 날짜는 다시 맞춘다
    public Trip nextTrip() {
        var next = new Trip(sequelOf(title), destination, null, null);
        next.previousTripId = id;
        next.updateRules(driverPaysFuel, refundNoShow, drinksSeparate);
        next.solo = solo;
        next.duo = duo;
        return next;
    }

    public Member addMember(AppUser user, String name, boolean host) {
        var member = new Member(this, user, name, host);
        members.add(member);
        return member;
    }

    // 나가기: 행은 남기고 나감 표시(Member.departed). 방장이 나가면 카카오 계정인 사람 중 먼저 들어온 사람이 잇는다
    // (손님은 다시 찾아올 수 없을 수 있다). 다 손님이면 먼저 들어온 손님
    public void departMember(Member member) {
        var wasHost = member.isHost();
        member.depart();
        var rest = getMembers();
        if (!wasHost || rest.isEmpty()) return;
        var appMembers = getAppMembers();
        if (appMembers.isEmpty()) return;
        appMembers.stream().filter(m -> !m.isGuest()).findFirst().orElse(appMembers.get(0)).makeHost();
    }

    // 방 이름·지역 고치기(방장). 이름이 비면 그대로 둔다
    public void rename(String title, String destination) {
        if (title != null && !title.isBlank()) this.title = title.strip();
        this.destination = destination == null || destination.isBlank() ? null : destination.strip();
    }

    // 방장 넘기기. 넘겨받는 사람은 지금 방에 있는 사람이어야 한다
    public void handOver(Member from, Member to) {
        from.stepDown();
        to.makeHost();
    }

    public void drawRooms(List<List<Long>> rooms, String by) {
        roomDraw = rooms.stream()
                .map(room -> room.stream().map(String::valueOf).collect(Collectors.joining(ID_SEPARATOR)))
                .collect(Collectors.joining(ROOM_SEPARATOR));
        roomDrawCount = (roomDrawCount == null ? 0 : roomDrawCount) + 1;
        roomDrawBy = by;
    }

    public void drawDuty(String name, Member picked, String by) {
        dutyName = name;
        dutyMemberId = picked.getId();
        dutyCount = (dutyCount == null ? 0 : dutyCount) + 1;
        dutyBy = by;
    }

    // 뽑기 결과를 방마다 사람 id 목록으로. 아직 안 뽑았으면 빈 목록
    public List<List<Long>> roomDrawIds() {
        if (roomDraw == null) return List.of();
        return Arrays.stream(roomDraw.split(Pattern.quote(ROOM_SEPARATOR)))
                .map(room -> Arrays.stream(room.split(ID_SEPARATOR)).filter(part -> !part.isBlank())
                        .map(Long::valueOf).toList())
                .toList();
    }

    public void updateMeet(LocalTime meetTime, String meetPlace) {
        this.meetTime = meetTime;
        this.meetPlace = meetPlace == null || meetPlace.isBlank() ? null : meetPlace.strip();
    }

    public void stopAtMart(String name, double x, double y) {
        this.martName = name;
        this.martX = x;
        this.martY = y;
    }

    public void skipMart() {
        this.martName = null;
        this.martX = null;
        this.martY = null;
    }

    public void updatePeriod(LocalDate startDate, LocalDate endDate) {
        this.startDate = startDate;
        this.endDate = endDate;
        members.forEach(member -> member.clearDaysOutside(startDate, endDate));
    }

    public void changeSolo(boolean solo) {
        this.solo = solo;
        if (solo) duo = false;
    }

    public void changeDuo(boolean duo) {
        this.duo = duo;
        if (duo) solo = false;
    }

    public void updateRules(Boolean driverPaysFuel, Boolean refundNoShow, Boolean drinksSeparate) {
        this.driverPaysFuel = driverPaysFuel;
        this.refundNoShow = refundNoShow;
        this.drinksSeparate = drinksSeparate;
    }

    public Long getId() { return id; }
    public Long getPreviousTripId() { return previousTripId; }
    public String getInviteCode() { return inviteCode; }

    // 방장이 "초대 링크 새로 만들기"를 누르면 옛 링크는 404 가 된다. 뺀 손님이 새 이름으로 다시 들어오는 것까지 막으려고
    public void renewInviteCode() {
        inviteCode = newInviteCode();
    }

    private static String newInviteCode() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, INVITE_CODE_LENGTH);
    }
    public String getTitle() { return title; }
    public String getDestination() { return destination; }
    public LocalDate getStartDate() { return startDate; }
    // 오는 날이 빈 옛 방은 화면이 "당일"로 적는다. 셈도 그날 돌아온 것으로 해야 정산이 끝난다
    public LocalDate getEndDate() { return (endDate == null) ? startDate : endDate; }

    // 떠난 날부터. 같이 쓴 돈이 생겼다고 보는 때라 나가기·정산이 이것으로 갈린다.
    // 알고 둔 한계: 날짜를 안 정한 방은 늘 떠나기 전이고, 방장이 날짜를 뒤로 미루면 다시 떠나기 전이 된다
    public boolean isStarted() { return startDate != null && !startDate.isAfter(LocalDate.now()); }

    public Boolean getDriverPaysFuel() { return driverPaysFuel; }
    public Boolean getRefundNoShow() { return refundNoShow; }
    public Boolean getDrinksSeparate() { return drinksSeparate; }

    // 규칙은 안 정했으면 null 이다. 정산은 아래 셋으로 "켜졌는가"만 본다
    public boolean isDriverExemptFromFuel() { return Boolean.FALSE.equals(driverPaysFuel); }
    public boolean isDrinksSplitAmongDrinkers() { return Boolean.TRUE.equals(drinksSeparate); }
    public boolean isStayOwedAfterLeaving() { return Boolean.FALSE.equals(refundNoShow); }

    public boolean isSolo() { return Boolean.TRUE.equals(solo) && getMembers().size() == 1; }
    public boolean isDuo() { return Boolean.TRUE.equals(duo) && getMembers().size() <= 2; }

    // 혼자나 둘이면 역할을 나눌 일이 없어 설문을 묻지 않는다
    public boolean isSurveyNeeded() { return !isSolo() && !isDuo(); }

    public LocalTime getMeetTime() { return meetTime; }
    public String getMeetPlace() { return meetPlace; }
    public String getMartName() { return martName; }
    public Double getMartX() { return martX; }
    public Double getMartY() { return martY; }
    public String getRoomDraw() { return roomDraw; }
    public Integer getRoomDrawCount() { return roomDrawCount; }
    public String getRoomDrawBy() { return roomDrawBy; }
    public String getDutyName() { return dutyName; }
    public Long getDutyMemberId() { return dutyMemberId; }
    public Integer getDutyCount() { return dutyCount; }
    public String getDutyBy() { return dutyBy; }

    // 지금 방에 있는 사람. 화면·역할·숙소·장보기·인원 셈은 모두 이것만 본다
    public List<Member> getMembers() { return members.stream().filter(m -> !m.isDeparted()).toList(); }

    // 앱을 여는 사람만. 이름만 넣은 사람은 돈(1인 금액·정산)에는 들고 설문·역할·날짜·방장에서는 빠진다
    public List<Member> getAppMembers() { return getMembers().stream().filter(m -> !m.isNameOnly()).toList(); }

    // 나간 사람까지. 정산만 쓴다(먼저 낸 돈, 보낸 돈, 예약금 규칙)
    public List<Member> getEveryone() { return members; }

    // 같이 쓴 돈의 몫을 지는 사람. 지금 있는 사람에 여행을 떠난 뒤 나간 사람을 더한다
    public List<Member> getSharers() { return members.stream().filter(Member::isSharer).toList(); }
}
