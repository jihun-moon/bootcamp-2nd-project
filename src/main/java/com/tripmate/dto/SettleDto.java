package com.tripmate.dto;

import com.tripmate.entity.Expense;
import com.tripmate.entity.ExpenseKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class SettleDto {

    private SettleDto() {
    }

    // POST /api/trips/1/expenses  { "kind": "STAY", "memo": "숲속 독채 잔금", "amount": 476000, "sharerIds": null }
    // 낸 사람은 요청한 본인. sharerIds 가 null·빈 값이면 기본(모두·규칙대로), 고르면 그 사람들끼리만.
    // detail 은 산 것("삼겹살 32,000 · 상추 3,000"), 없어도 된다.
    // sameOk 는 같은 사람이 낸 같은 금액이 이미 있어도 적겠다고 답한 것
    public record ExpenseRequest(@NotNull ExpenseKind kind, @Size(max = 40) String memo,
            @Positive @Max(100_000_000) int amount, @Size(max = 100) Set<Long> sharerIds, Long payerId,
            LocalDate spentOn, Boolean sameOk, @Size(max = Expense.MAX_DETAIL) String detail) {
    }

    // POST /api/trips/1/expenses/photo  { "image": "/9j/4AAQ..." }   화면이 줄인 JPEG 를 base64 로(앞의 data: 는 뗀다)
    // 1600px·화질 0.85 로 줄이면 보통 300KB 안팎이라 넉넉히 2MB 까지
    public record Photo(@NotBlank @Size(max = 2_000_000) String image) {
    }

    // { "amount": 64000, "kind": "FOOD", "memo": "가평 하나로마트", "detail": "삼겹살 32,000 · 소주 8,000",
    //   "drinkAmount": 8000 }   못 읽으면 amount 0. drinkAmount 는 그 가운데 술값
    public record PhotoRead(int amount, String kind, String memo, String detail, int drinkAmount) {
    }

    // GET /api/trips/1/settlement
    // { "total": 612000, "lines": [...], "balances": [...],
    //   "transfers": [ { "fromName": "민지", "toName": "준호", "amount": 32000 } ] }
    // transfers 는 아직 남은 보낼 줄, payments 는 "보냈어요/받았어요"로 끝난 줄
    // dues 는 미리 걷는 회비(없으면 null), recorderIds 는 남이 낸 돈도 대신 적을 수 있는 사람(방장·총무).
    // leftMembers 는 떠난 뒤에 나간 사람. 이 사람이 나가기 전에 적은 돈은 그때 나눈 대로 굳어서 규칙을 바꿔도 그대로다
    public record Board(int total, List<Line> lines, List<Balance> balances, List<Transfer> transfers,
            List<Paid> payments, Boolean driverPaysFuel, Boolean drinksSeparate, Boolean refundNoShow,
            Dues dues, List<Long> recorderIds, List<LeftMember> leftMembers, boolean sharersKept) {
    }

    // { "id": 3, "name": "도윤(나감)" }   칸 이름은 방 사람(TripDto.MemberResponse)과 같다. 화면이 둘을 이어 붙여 고르게 한다
    public record LeftMember(Long id, String name) {
    }

    // 회비: 1인 얼마를 누구에게, 다 낸 사람 id, 아직 더 낼 돈(사람 id -> 원, 다 낸 사람은 없다),
    // 걷힌 돈(총무 몫은 빼고 센다), 그 가운데 총무가 쓴 돈.
    // pending 은 여행이 아직 안 끝남. 그동안은 보낼 줄 대신 "다녀와서 남은 회비를 나눠요"로 보인다(걷자마자 돌려주라는 줄이 뜨지 않게)
    public record Dues(int amount, Long collectorId, String collectorName, List<Long> paidIds,
            Map<Long, Integer> left, int collected, int spent, boolean pending) {
    }

    // PUT /api/trips/1/dues  { "amount": 100000, "collectorId": 3 }   방장이나 지금 총무
    public record DuesRequest(@Min(1000) @Max(10_000_000) int amount, @NotNull Long collectorId) {
    }

    // POST /api/trips/1/payments  { "fromId": 2, "toId": 1, "amount": 20000 }   보낸 사람·받은 사람·방장만
    // lastPaymentId 는 화면이 본 마지막 송금(없으면 0)
    public record PaymentRequest(@NotNull Long fromId, @NotNull Long toId, @Positive @Max(100_000_000) int amount,
            Long lastPaymentId) {
    }

    // POST /api/trips/1/payments/all  { "sending": true, "total": 1673500 }   내가 보낼(sending) 줄이나 받을 줄 모두
    // total 은 화면에서 본 합. 그새 금액이 바뀌었으면 하나도 적지 않는다
    public record AllPaidRequest(@NotNull Boolean sending, @Positive int total) {
    }

    public record Paid(Long id, Long fromId, String fromName, Long toId, String toName, int amount,
            Long markedById, String markedByName, boolean dues) {
    }

    // 적었으면 board, 같은 돈이 이미 있어 안 적었으면 same
    public record AddResult(Board board, Line same) {
    }

    // 낸 돈 한 줄. shopping 이 true 면 장보기 표에서 온 줄이라 여기서는 못 지운다(장보기 화면에서 고친다)
    // sharedBy 는 직접 고른 나눌 사람 수(기본이면 null). 화면에 "2명만"처럼 보인다
    // sharerIds 는 이 돈을 실제로 나눈 사람. 정산 화면이 "내 몫"을 종류마다 풀어 보일 때 쓴다
    public record Line(Long id, Long payerId, String payerName, String kind, String label, int amount, boolean shopping,
            Integer sharedBy, LocalDate spentOn, List<Long> sharerIds, String detail) {
    }

    // 사람마다: 낸 돈, 몫
    public record Balance(Long memberId, String name, int paid, int share) {
    }

    public record Transfer(Long fromId, String fromName, Long toId, String toName, int amount) {
    }

    // 로그인 없이 보는 정산(/s/{code}). 정산 화면 값에서 사람별 몫(balances)·규칙은 빼고 보낼 줄·낸 돈·끝난 줄만
    public record Shared(Long tripId, String title, String destination, LocalDate startDate, LocalDate endDate,
            int total, List<Line> lines, List<Transfer> transfers, List<Paid> payments, boolean duesPending) {

        // 다른 화면(common.js formatPeriod)과 같은 꼴: "1월 15일(금) ~ 17일(일) · 2박 3일", 하루면 "1월 15일(금) 당일"
        public String period() {
            if (startDate == null) return null;
            var start = startDate.getMonthValue() + "월 " + dayOf(startDate);
            if (endDate == null || endDate.equals(startDate)) return start + " 당일";
            var nights = ChronoUnit.DAYS.between(startDate, endDate);
            var endMonth = endDate.getMonthValue() == startDate.getMonthValue() ? "" : endDate.getMonthValue() + "월 ";
            return start + " ~ " + endMonth + dayOf(endDate) + " · " + nights + "박 " + (nights + 1) + "일";
        }

        private static String dayOf(LocalDate date) {
            var weekday = date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN);
            return date.getDayOfMonth() + "일(" + weekday + ")";
        }
    }

    // PUT /api/trips/1/settlement/link -> { "code": "Qm9vdGNhbXAtMi10cmlw" }  주소는 /s/{code}
    public record Link(String code) {
    }
}
