package com.tripmate.dto;

import com.tripmate.entity.AppUser;
import com.tripmate.entity.Member;
import com.tripmate.entity.Trip;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class TripDto {

    private TripDto() {
    }

    // { "title": "겨울 펜션 2박 3일", "destination": "가평", "startDate": "2027-01-15", "endDate": "2027-01-17" }
    public record CreateRequest(@NotBlank @Size(max = 100) String title, @Size(max = 100) String destination,
            LocalDate startDate, LocalDate endDate) {
    }

    // PUT /api/trips/1/auto-talk  { "on": true }
    public record AutoTalk(boolean on) {
    }

    // { "on": true }   혼자 가는 여행. 친구 부르기·설문·역할을 묻지 않는다
    public record Solo(boolean on) {
    }

    // { "on": true }   둘이 가는 여행. 설문·역할·돈 규칙·회비를 묻지 않는다
    public record Duo(boolean on) {
    }

    // PUT /api/trips/1/rules  { "driverPaysFuel": false, "refundNoShow": false, "drinksSeparate": true }
    // 칸마다 null 이면 "아직 안 정함". 세 칸을 한 번에 보내 덮어쓴다
    public record Rules(Boolean driverPaysFuel, Boolean refundNoShow, Boolean drinksSeparate) {

        static Rules from(Trip trip) {
            return new Rules(trip.getDriverPaysFuel(), trip.getRefundNoShow(), trip.getDrinksSeparate());
        }
    }

    // meId 는 요청한 사람의 이 방 참여자 id. 화면이 "나"를 고르는 단계 없이 바로 쓴다.
    // autoTalk 은 내가 방장으로서 켜 둔 때맞춰 카톡 보내기(다른 사람에게는 늘 false).
    // nextTripId 는 이 방에서 이어 만든 다음 여행 방(없으면 null). 개요가 "2탄 방이 열렸어요"를 띄운다
    public record Response(Long id, String title, String destination, LocalDate startDate, LocalDate endDate,
            String inviteCode, Long meId, List<MemberResponse> members, Rules rules, Long nextTripId,
            Meet meet, RoomDraw roomDraw, DutyDraw dutyDraw, boolean autoTalk, boolean solo, boolean duo) {

        public static Response of(Trip trip, Member me) {
            return of(trip, me, null);
        }

        public static Response of(Trip trip, Member me, Long nextTripId) {
            var members = trip.getMembers().stream().map(MemberResponse::from).toList();
            var meet = new Meet(trip.getMeetTime(), trip.getMeetPlace());
            return new Response(trip.getId(), trip.getTitle(), trip.getDestination(), trip.getStartDate(),
                    trip.getEndDate(), trip.getInviteCode(), me.getId(), members, Rules.from(trip), nextTripId,
                    meet, RoomDraw.from(trip), DutyDraw.from(trip), me.isAutoTalk(), trip.isSolo(),
                    trip.isDuo());
        }
    }

    // POST /api/trips/1/next -> { "tripId": 7, "created": true, "memberCount": 8 }  이미 누가 만들었으면 created 가 false 이고 그 방
    public record Next(Long tripId, boolean created, int memberCount) {
    }

    // GET /api/me/trips 의 한 줄. 첫 화면에서 들어갈 방을 고르는 데 필요한 것만.
    // todo 는 이 방에서 "내가" 아직 안 한 일(급한 순서): invite(혼자 있는 방장) → survey → dates(방 날짜가 없고 내 되는 날도 없음).
    // 알림을 보내는 대신 로그인해 첫 화면에 오면 바로 보이게 한다. 다녀온 방은 이제 와서 할 일이 아니라 비운다
    public record Summary(Long id, String title, String destination, LocalDate startDate, LocalDate endDate,
            Long memberId, int memberCount, long surveyDone, boolean host, List<String> todo) {

        public static Summary of(Trip trip, AppUser user) {
            var members = trip.getMembers();
            var me = members.stream().filter(m -> m.belongsTo(user)).findFirst().orElse(null);
            var host = me != null && me.isHost();
            var todo = new ArrayList<String>();
            var over = trip.getEndDate() != null && trip.getEndDate().isBefore(LocalDate.now());
            if (me != null && !over) {
                if (host && members.size() == 1 && !trip.isSolo()) todo.add("invite");
                if (!me.isSurveyDone() && trip.isSurveyNeeded()) todo.add("survey");
                else if (trip.getStartDate() == null && me.getAvailableDates().isEmpty()) todo.add("dates");
            }
            var appMembers = trip.getAppMembers();
            var surveyDone = appMembers.stream().filter(Member::isSurveyDone).count();
            return new Summary(trip.getId(), trip.getTitle(), trip.getDestination(), trip.getStartDate(),
                    trip.getEndDate(), me == null ? null : me.getId(), appMembers.size(), surveyDone, host, todo);
        }
    }

    // PUT /api/trips/1/members/2/dates  { "dates": ["2027-01-15", "2027-01-16", "2027-01-17"] }
    public record DatesRequest(@NotNull @Size(max = 62) Set<LocalDate> dates) {
    }

    // GET /api/trips/1/dates -> { "memberCount": 8, "responded": 5, "available": { "2027-01-15": [1, 2, 5] } }
    // 화면이 겹치는 날과 좋은 날짜 후보(2박·1박·당일)를 센다
    public record DatesBoard(int memberCount, int responded, Map<LocalDate, List<Long>> available) {
    }

    // PUT /api/trips/1/period  { "startDate": "2027-01-15", "endDate": "2027-01-17" }  방장이 후보 하나를 고른다
    public record PeriodRequest(@NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    // POST /api/trips/1/members  { "name": "할머니" }   이름만 넣기(방장)
    public record NameOnlyRequest(String name) {
    }

    // 새로 만든 초대 코드. 화면이 /join/코드 로 링크를 다시 짓는다
    public record Invite(String inviteCode) {
    }

    // POST /api/invites/{inviteCode} 의 응답. 화면이 이 방으로 옮겨 간다. surveyNeeded 가 false 면 설문 말고 개요로
    public record Joined(Long tripId, boolean surveyNeeded) {
    }

    // GET /join/{inviteCode} 화면의 og 태그. 카톡 미리보기에 방 이름·참여 수와 여행지 사진 그림(image, /img/share/...)이 뜬다.
    // photo 는 초대 화면 맨 위에 까는 글 없는 여행지 사진. surveyNeeded 가 false 면 둘이 가는 방이라 "설문 1분" 안내를 안 그린다
    public record InvitePreview(String title, String description, String image, String photo, boolean surveyNeeded) {
    }

    public record MemberResponse(Long id, String name, boolean host, boolean surveyDone, String imageUrl,
            boolean drinks, boolean guest, boolean nameOnly, LocalDate arriveOn, LocalDate leaveOn) {

        static MemberResponse from(Member member) {
            return new MemberResponse(member.getId(), member.getName(), member.isHost(), member.isSurveyDone(),
                    member.getImageUrl(), member.drinks(), member.isGuest(), member.isNameOnly(),
                    member.getArriveOn(), member.getLeaveOn());
        }
    }

    // POST /api/trips/1/members/9/merge  { "intoId": 2 }   방장만. 9번(새 브라우저로 다시 온 "민지(2)")을 2번 자리로
    public record MergeRequest(@NotNull Long intoId) {
    }

    // POST /api/invites/3f9a1c2b7d4e/guest  { "name": "민재" }   로그인 없이 이름만
    public record GuestRequest(@NotBlank @Size(max = 20) String name) {
    }

    // PUT /api/trips/1  { "title": "강릉 우정 여행", "destination": "강릉" }   방장만
    public record RenameRequest(@NotBlank @Size(max = 100) String title, @Size(max = 100) String destination) {
    }

    // PUT /api/trips/1/host  { "memberId": 3 }   방장만. 넘기면 나는 참여자가 된다
    public record HostRequest(@NotNull Long memberId) {
    }

    // POST /api/trips/1/room-draw  { "rooms": 2 }   방 사람 누구나. 2~6개 방
    public record DrawRequest(@Min(2) @Max(6) int rooms) {
    }

    // 뽑기 결과: 방마다 이름. 나간 사람은 빠진다. 아직 안 뽑았으면 null
    public record RoomDraw(List<List<String>> rooms, int count, String by) {

        static RoomDraw from(Trip trip) {
            if (trip.getRoomDraw() == null) return null;
            var names = trip.getMembers().stream().collect(Collectors.toMap(Member::getId, Member::getName));
            var rooms = trip.roomDrawIds().stream()
                    .map(room -> room.stream().filter(names::containsKey).map(names::get).toList())
                    .toList();
            return new RoomDraw(rooms, trip.getRoomDrawCount(), trip.getRoomDrawBy());
        }
    }

    // POST /api/trips/1/duty-draw  { "duty": "설거지" }   방 사람 누구나
    public record DutyRequest(@NotBlank @Size(max = 20) String duty) {
    }

    // 마지막 당번: { "duty": "설거지", "name": "도윤", "count": 3, "by": "민지" }. 아직이거나 그 사람이 나갔으면 null
    public record DutyDraw(String duty, String name, int count, String by) {

        static DutyDraw from(Trip trip) {
            return trip.getMembers().stream()
                    .filter(member -> member.getId().equals(trip.getDutyMemberId())).findFirst()
                    .map(member -> new DutyDraw(trip.getDutyName(), member.getName(), trip.getDutyCount(),
                            trip.getDutyBy()))
                    .orElse(null);
        }
    }

    // PUT /api/trips/1/meet  { "time": "08:00", "place": "합정역 2번 출구" }   둘 다 null 이면 지운다
    public record Meet(LocalTime time, @Size(max = 40) String place) {
    }

    // PUT /api/trips/1/members/2/drinks  { "drinks": false }
    public record DrinksRequest(boolean drinks) {
    }

    // PUT /api/trips/1/members/2/days  { "arriveOn": "2026-12-20", "leaveOn": null }   비우면 처음부터 끝까지
    public record DaysRequest(LocalDate arriveOn, LocalDate leaveOn) {
    }
}
