package com.tripmate.dto;

import com.tripmate.entity.DrinkLevel;
import com.tripmate.entity.ShoppingItem;
import com.tripmate.entity.ShoppingPlan;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class ShoppingDto {

    private ShoppingDto() {
    }

    // GET /api/trips/1/shopping
    // { "people": 8, "nights": 2, "drinkers": 6, "meatGrams": 300, "drinkLevel": "NORMAL",
    //   "items": [{ "key": "PORK_BELLY", "label": "삼겹살", "group": "고기", "quantity": "3.4kg",
    //               "buyerId": 2, "buyerName": "민지", "amount": 52000, "checked": true }],
    //   "extras": [{ "id": 3, "label": "마시멜로", "quantity": "2봉", "bring": false, "addedById": 2, ... }],
    //   "removed": [{ "key": "SOJU", "label": "소주" }], "spent": 52000, "perPerson": 6500,
    //   "memo": "숯은 펜션에 있대\n민수는 새우 못 먹음" }
    // extras 는 방 사람이 직접 더한 줄. spent 에 같이 들어간다. removed 는 이 방이 뺀 기본 줄(다시 넣을 수 있다)
    public record Board(int people, int nights, int drinkers, int meatGrams, DrinkLevel drinkLevel,
            List<Item> items, List<Extra> extras, List<Removed> removed, int spent, int perPerson, String memo) {
    }

    public record Removed(ShoppingItem key, String label) {
    }

    // bring 이 true 면 사는 게 아니라 챙겨 가는 줄("내가 챙길게", 쓴 돈 없음). checked 는 담았어요·챙겼어요
    public record Item(ShoppingItem key, String label, String group, String quantity, Long buyerId,
            String buyerName, Integer amount, boolean bring, boolean checked) {
    }

    // 직접 더한 줄. 정해진 줄(Item)과 같은 칸에 id·더한 사람만 더 있다. group 은 늘 "직접 더한 것"
    public record Extra(Long id, String label, String group, String quantity, Long buyerId, String buyerName,
            Integer amount, boolean bring, boolean checked, Long addedById) {
    }

    // POST /api/trips/1/shopping/extras  { "label": "마시멜로", "quantity": "2봉", "bring": false }
    // quantity 는 몰라도 된다. mine 이 true 면 더하면서 바로 내가 맡는다(방 비서 "과자는 내가 살게")
    public record ExtraRequest(@NotBlank @Size(max = 20) String label, @Size(max = 10) String quantity,
            boolean bring, Boolean mine) {
    }

    // PUT /api/trips/1/shopping/plan  { "meatGrams": 300 }   바꿀 칸만 보낸다. 술 마시는 사람을 한 번도 안 정했으면 각자 고른 "술 마셔요"로 센다
    public record PlanRequest(@Min(0) @Max(100) Integer drinkers, @Min(100) @Max(600) Integer meatGrams,
            DrinkLevel drinkLevel) {
    }

    // PUT /api/trips/1/shopping/memo  { "memo": "숯은 펜션에 있대", "before": "" }
    // before 는 고치기 전에 본 글. 그사이 남이 고쳤으면 409 로 막아 남이 적은 줄을 덮지 않는다
    public record MemoRequest(@NotNull @Size(max = ShoppingPlan.MAX_MEMO) String memo, @NotNull String before) {
    }

    // PUT /api/trips/1/shopping/items/PORK_BELLY  { "amount": 52000 }   amount 는 산 뒤에 적는다(처음엔 null)
    public record ClaimRequest(@PositiveOrZero @Max(10_000_000) Integer amount) {
    }
}
