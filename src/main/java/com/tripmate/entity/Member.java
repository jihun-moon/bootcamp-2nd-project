package com.tripmate.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

// 그 방의 참여자. 계정(AppUser)과 따로 두어 방마다 이름이 달라도 되고, 예시 방처럼 계정 없는 참여자도 있을 수 있다
@Entity
@DynamicUpdate // 바뀐 칸만 저장한다. 통째로 저장하면 같은 순간 친구가 고친 다른 칸을 옛 값으로 덮는다
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"trip_id", "user_id"}))
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    @ManyToOne(fetch = FetchType.LAZY)
    private AppUser user;

    private String name;
    private boolean host;
    private boolean surveyDone;

    // 술 마시나. null 은 아직 안 고름 = 마신다고 본다(대부분 마신다, 안 마시는 사람만 끄게).
    // 장보기 술 양과, 규칙 "술값은 마신 사람만"일 때 정산에 쓴다
    private Boolean drinks;

    // 방을 나갔나. 행을 지우지 않는다: 먼저 낸 돈·보낸 돈은 정산에 남아야 하고(돌려받을 사람),
    // 규칙 "전날 빠지면 예약금 안 돌려줘요"면 숙소 몫도 그대로 진다. 그 밖의 화면·계산에서는 빠진다.
    // null 은 안 나감(기존 행에 NOT NULL 열을 더하면 운영 DB 갱신이 실패해서 Boolean)
    private Boolean departed;

    // 방장이 뺀 사람. 단톡방에 남은 옛 초대 링크로 다시 들어오지 못하게 둔다(스스로 나간 사람은 다시 올 수 있다).
    // departed 처럼 기존 행에 더하는 열이라 null 을 허용한다. 운영 DB 에는 schema-postgres.sql 이 열을 더한다
    private Boolean kicked;

    // 같은 사람의 다른 자리로 합쳐져 비운 자리. 나감과 달리 숙소 몫을 지지 않는다(그 몫은 남은 자리가 이미 진다)
    private Boolean merged;

    // 떠나는 날이 지난 뒤에 들어왔다. 옛 초대 링크로 잘못 들어와도 몫이 생겨서, 이런 사람은 보낼 돈이 남아도 방장이 뺄 수 있다.
    // 떠나는 날 들어온 사람은 같이 가는 친구라 표시하지 않는다(그날 만든 방은 모두가 그날 들어온다)
    private Boolean joinedAfterStart;

    // 여행을 떠난 뒤에 나갔다. 그때까지 같이 쓴 돈의 몫은 남는다. 안 그러면 다 보낸 정산이 다시 나뉘어 되살아난다.
    // 다시 들어와도 지우지 않는다. null 은 나간 적 없음, false 는 떠나기 전에 나간 적이 있음
    private Boolean leftAfterStart;

    // 늦게 오는 날·일찍 가는 날. 비면 처음부터 끝까지 함께. 그 밖의 날 쓴 돈(밥·술·기름값)은 기본으로 안 나눈다
    private LocalDate arriveOn;
    private LocalDate leaveOn;

    // 방장이 켠 "때맞춰 카톡 보내기"(ReminderService). 방장 이름으로 가는 카톡이라 방장을 그만두면 꺼진다.
    // null = 안 켬(기존 행에 NOT NULL 칸을 더하지 않게)
    private Boolean autoTalk;

    // 날짜 맞추기: 이 사람이 되는 날. 방에 날짜가 아직 없을 때 모아서 겹치는 날을 찾는다
    @ElementCollection
    @CollectionTable(name = "member_available_date")
    @Column(name = "available_date")
    private Set<LocalDate> availableDates = new HashSet<>();

    protected Member() {
    }

    Member(Trip trip, AppUser user, String name, boolean host) {
        this.trip = trip;
        this.user = user;
        this.name = name;
        this.host = host;
        this.joinedAfterStart = isAfterStartDate();
    }

    // 떠나는 날 들어온 사람은 같이 가는 친구다. 그다음 날부터를 늦게 들어온 것으로 본다
    private boolean isAfterStartDate() {
        return trip.getStartDate() != null && trip.getStartDate().isBefore(LocalDate.now());
    }

    // 이름에서 안 보이는 글자를 뺀다. 그중 U+202E 는 뒤 글자를 거꾸로 그려서 "지민"이 "민지"로 보이고 옆의 금액도 뒤집힌다.
    // 이모지를 잇는 U+200D 만 둔다. 보이는 글자가 하나도 없으면(카톡 "투명 이름") 부를 수 있게 "친구"라고 한다
    public static String cleanName(String name) {
        var visible = name.replaceAll("[\\p{Cc}\\p{Cf}&&[^\\u200D]]", "").strip();
        return plainName(visible).isEmpty() ? "친구" : visible;
    }

    // 같은 이름인지 견줄 때 쓰는 꼴. 띄어쓰기·괄호와 안 보이는 글자를 빼고, 자모로 풀려 저장된 한글과 전각 글자를 맞춘다.
    // U+115F·U+1160·U+2800 은 글자로 치지만 빈칸처럼 그려진다
    public static String plainName(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFKC)
                .replaceAll("[\\p{Cc}\\p{Cf}\\p{Z}\\p{M}()\\[\\]\\u115F\\u1160\\u2800]", "");
    }

    public void changeAvailableDates(Set<LocalDate> dates) {
        availableDates.clear();
        availableDates.addAll(dates);
    }

    public Set<LocalDate> getAvailableDates() { return availableDates; }

    void makeHost() {
        host = true;
    }

    void stepDown() {
        host = false;
        autoTalk = null;
    }

    // 손님이 카카오로 로그인하면 이 참여 자리(설문·표·장보기·정산이 걸린 행)를 카카오 계정으로 옮긴다
    public void reassign(AppUser account) {
        this.user = account;
    }

    // 이름만 쓰고 들어온 손님. 방장이 될 수 없다
    public boolean isGuest() { return user != null && user.isGuest(); }

    // 방장이 이름만 넣은 사람(할머니·아이처럼 링크를 안 누르는 사람). 계정이 없고 돈만 같이 나눈다.
    // 나중에 본인이 링크로 들어오면 방장이 "같은 사람" 합치기로 이 자리에 계정을 붙인다
    public boolean isNameOnly() { return user == null; }

    // 설문 답은 SurveyService 가 지운다. 표시도 같이 내려야 다시 들어왔을 때 설문을 다시 받는다.
    // 되는 날도 비운다. 정산에 필요한 것(이름, 술, 오는 날)만 남긴다
    void depart() {
        var cameBack = Boolean.FALSE.equals(leftAfterStart);
        leftAfterStart = isShareKept();
        // 떠나기 전에 나갔다가 다시 온 사람을 방장이 빼면 다시 오기 전으로 돌아간다. 밥값 몫은 없고 숙소 몫은 규칙대로
        if (cameBack && !leftAfterStart) joinedAfterStart = null;
        departed = true;
        host = false;
        autoTalk = null;
        surveyDone = false;
        availableDates.clear();
    }

    public void rejoin() {
        // 못 간다고 나갔던 사람이 다녀온 뒤 옛 링크를 누르면 늦게 들어온 사람과 같다. 떠난 뒤에 나갔다 온 사람은 같이 갔던 친구다
        if (!isLeftAfterStart()) {
            joinedAfterStart = isAfterStartDate();
            leftAfterStart = isMerged() ? null : false;
        }
        departed = null;
        merged = null;
    }

    public boolean isDeparted() { return Boolean.TRUE.equals(departed); }

    public boolean isJoinedAfterStart() { return Boolean.TRUE.equals(joinedAfterStart); }

    // 지금 나가면 같이 쓴 돈의 몫이 남나
    public boolean isShareKept() { return trip.isStarted() && !isShareless(); }

    // 나갔어도 숙소 몫을 지나(규칙 "예약금 안 돌려줘요"). 떠나기 전에 나간 사람도 진다
    public boolean isStayOwed() { return isDeparted() && !isShareless(); }

    // 나가면 몫이 하나도 안 남는 자리: 원래 자리와 합친 자리, 떠난 뒤에 들어와서 방장이 뺀 사람
    private boolean isShareless() { return isMerged() || (isKicked() && isJoinedAfterStart()); }

    // 떠난 뒤에 나간 적이 있나. 다시 들어왔어도 그때 굳은 줄은 그대로다
    public boolean isLeftAfterStart() { return Boolean.TRUE.equals(leftAfterStart); }

    public boolean isSharer() { return !isDeparted() || isLeftAfterStart(); }

    public boolean isKicked() { return Boolean.TRUE.equals(kicked); }

    public void markKicked() {
        kicked = true;
    }

    public boolean isMerged() { return Boolean.TRUE.equals(merged); }

    public void markMerged() {
        merged = true;
    }

    // 여행 날짜가 바뀌면 새 날짜 밖으로 나간 오는 날·가는 날은 비운다
    void clearDaysOutside(LocalDate start, LocalDate end) {
        if (arriveOn != null && (arriveOn.isBefore(start) || arriveOn.isAfter(end))) arriveOn = null;
        if (leaveOn != null && (leaveOn.isBefore(start) || leaveOn.isAfter(end))) leaveOn = null;
        // 미룬 여행이면 지금 있는 사람은 모두 떠나기 전에 온 친구다
        if (!isDeparted() && !isAfterStartDate()) joinedAfterStart = false;
    }

    public void changeDays(LocalDate arriveOn, LocalDate leaveOn) {
        this.arriveOn = arriveOn;
        this.leaveOn = leaveOn;
    }

    public LocalDate getArriveOn() { return arriveOn; }
    public LocalDate getLeaveOn() { return leaveOn; }

    // 그날 아직 안 왔거나 벌써 갔다. 날짜를 모르는 돈(day 가 null)은 늘 함께로 본다
    public boolean isAwayOn(LocalDate day) {
        if (day == null) return false;
        return (arriveOn != null && day.isBefore(arriveOn)) || (leaveOn != null && day.isAfter(leaveOn));
    }

    public boolean isAutoTalk() { return Boolean.TRUE.equals(autoTalk); }

    public void changeAutoTalk(boolean on) {
        this.autoTalk = on;
    }

    public void changeDrinks(boolean drinks) {
        this.drinks = drinks;
    }

    public boolean drinks() { return !Boolean.FALSE.equals(drinks); }

    public void finishSurvey() {
        surveyDone = true;
    }

    public boolean belongsTo(AppUser other) {
        return user != null && user.getId().equals(other.getId());
    }

    public Trip getTrip() { return trip; }
    public AppUser getUser() { return user; }
    public Long getId() { return id; }
    public String getName() { return name; }
    public boolean isHost() { return host; }
    public boolean isSurveyDone() { return surveyDone; }
    public String getImageUrl() { return user == null ? null : user.getProfileImageUrl(); }
}
