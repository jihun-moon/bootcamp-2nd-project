package com.tripmate.service;

import com.tripmate.dto.ShoppingDto;
import com.tripmate.entity.DrinkLevel;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.ShoppingClaim;
import com.tripmate.entity.ShoppingExtra;
import com.tripmate.entity.ShoppingItem;
import com.tripmate.entity.ShoppingPlan;
import com.tripmate.entity.Trip;
import com.tripmate.repository.ShoppingClaimRepository;
import com.tripmate.repository.ShoppingExtraRepository;
import com.tripmate.repository.ShoppingPlanRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ShoppingService {

    // 직접 더한 줄은 방마다 30줄까지. 정해진 목록이 스무 줄 남짓이라 넉넉하고, 장난으로 수백 줄을 넣지 못하게
    private static final int MAX_EXTRAS = 30;
    // 메모에서 누르면 담은 것으로 바뀌는 줄. "- 삼겹살 2kg" 은 아직, "✓ 삼겹살 2kg" 은 담은 것(common.js drawMemo 와 같다)
    private static final String MEMO_LINE = "- ";
    private static final String MEMO_DONE = "✓ ";
    private static final String MEMO_TO_BUY = "살 것";
    private static final String EXTRA_GROUP = "직접 더한 것";

    private final TripRepository tripRepository;
    private final ShoppingPlanRepository planRepository;
    private final ShoppingClaimRepository claimRepository;
    private final ShoppingExtraRepository extraRepository;
    private final ApplicationEventPublisher events;

    public ShoppingService(TripRepository tripRepository, ShoppingPlanRepository planRepository,
                           ShoppingClaimRepository claimRepository, ShoppingExtraRepository extraRepository,
                           ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.planRepository = planRepository;
        this.claimRepository = claimRepository;
        this.extraRepository = extraRepository;
        this.events = events;
    }

    // 장보기 판: 방 인원·날짜와 기준(고기 굽는 횟수, 1인 고기, 술 마시는 사람)으로 목록을 세고, 줄마다 누가 사는지와 쓴 돈을 붙인다
    @Transactional(readOnly = true)
    public ShoppingDto.Board board(Long tripId) {
        var trip = tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var people = trip.getMembers().size();
        // 날짜가 아직이면 1박으로 센다. 당일치기는 0박이라 아침 해 먹을 일이 없다
        var nights = (trip.getStartDate() == null || trip.getEndDate() == null) ? 1
                : (int) Math.max(0, ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()));
        var plan = planRepository.findByTripId(tripId);
        // 방장이 따로 정하지 않았으면 각자 고른 "술 마셔요"로 센다
        var drinking = (int) trip.getMembers().stream().filter(Member::drinks).count();
        var drinkers = Math.min(people, plan.map(ShoppingPlan::getDrinkers).orElse(drinking));
        // 날짜를 줄였으면 끼니도 그 안에서만. 고기는 떠난 날부터 오는 날까지 하루 한 번으로 본다
        var bbqMeals = Math.min(nights + 1, plan.map(ShoppingPlan::getBbqMeals).orElse(ShoppingPlan.DEFAULT_MEALS));
        var breakfasts = Math.min(nights, plan.map(ShoppingPlan::getBreakfasts).orElse(ShoppingPlan.DEFAULT_MEALS));
        var meatGrams = plan.map(ShoppingPlan::getMeatGrams).orElse(ShoppingPlan.DEFAULT_MEAT_GRAMS);
        var drinkLevel = plan.map(ShoppingPlan::getDrinkLevel).orElse(DrinkLevel.NORMAL);
        var removedItems = plan.map(ShoppingPlan::getRemovedItems).orElse(Set.of());
        // 목살을 뺀 방은 그만큼을 삼겹살로 산다
        var basis = new ShoppingItem.Basis(people, drinkers, nights, bbqMeals, breakfasts, meatGrams, drinkLevel,
                removedItems.contains(ShoppingItem.PORK_NECK));

        var claimByItem = claimRepository.findByTripId(tripId).stream()
                .collect(Collectors.toMap(ShoppingClaim::getItem, Function.identity()));
        // 이미 맡은 줄은 인원·날짜가 바뀌어 필요 없어져도 보인다. 숨기면 쓴 돈이 어디서 왔는지 모른다
        var needed = Arrays.stream(ShoppingItem.values())
                .filter(item -> item.isNeeded(basis) || claimByItem.containsKey(item)).toList();
        var removed = needed.stream().filter(removedItems::contains)
                .map(item -> new ShoppingDto.Removed(item, item.getLabel(), item.isBring())).toList();
        var checkedItems = plan.map(ShoppingPlan::getCheckedItems).orElse(Set.of());
        var items = needed.stream().filter(item -> !removedItems.contains(item))
                .map(item -> itemOf(item, item.quantity(basis), claimByItem.get(item), checkedItems.contains(item)))
                .toList();
        var extras = extraRepository.findByTripIdOrderById(tripId).stream().map(ShoppingService::extraOf).toList();
        var spent = claimByItem.values().stream().mapToInt(c -> c.getAmount() == null ? 0 : c.getAmount()).sum()
                + extras.stream().mapToInt(e -> e.amount() == null ? 0 : e.amount()).sum();
        var perPerson = people == 0 ? 0 : Money.roundUpToHundred(spent / (double) people);
        return new ShoppingDto.Board(people, nights, bbqMeals, breakfasts, drinkers, meatGrams, drinkLevel,
                items, extras, removed, spent, perPerson, plan.map(ShoppingPlan::getMemo).orElse(""));
    }

    @Transactional
    public ShoppingDto.Board savePlan(Long tripId, ShoppingDto.PlanRequest req) {
        var plan = planOf(lockTrip(tripId));
        plan.change(req.drinkers(), req.meatGrams(), req.drinkLevel());
        plan.changeMeals(req.bbqMeals(), req.breakfasts());
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 다 같이 보는 메모. 방 사람 누구나 고친다
    @Transactional
    public ShoppingDto.Board saveMemo(Long tripId, ShoppingDto.MemoRequest req) {
        var plan = planOf(lockTrip(tripId));
        if (!plan.getMemo().equals(req.before())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "그사이 다른 사람이 메모를 수정했어요");
        }
        plan.writeMemo(req.memo().strip());
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 메모를 고치기로 열지 않고 살 것 한 줄만 보탠다. "살 것" 묶음이 있으면 그 끝에, 없으면 메모 맨 끝에
    @Transactional
    public ShoppingDto.Board addMemoLine(Long tripId, String text) {
        var plan = planOf(lockTrip(tripId));
        var lines = memoLines(plan);
        var title = lines.stream().filter(line -> line.startsWith(MEMO_TO_BUY)).findFirst();
        var at = title.map(lines::indexOf).orElse(lines.size() - 1) + 1;
        while (title.isPresent() && at < lines.size() && isMemoItem(lines.get(at))) at++;
        lines.add(at, MEMO_LINE + text.strip().replaceAll("\\s+", " "));
        return writeMemoLines(tripId, plan, lines);
    }

    // 마트에서 여럿이 한꺼번에 눌러도 서로 덮지 않게, 글 전체를 다시 보내지 않고 그 줄만 바꾼다
    @Transactional
    public ShoppingDto.Board checkMemoLine(Long tripId, String text, boolean checked) {
        var plan = planOf(lockTrip(tripId));
        var lines = memoLines(plan);
        var before = lines.indexOf((checked ? MEMO_LINE : MEMO_DONE) + text);
        var after = (checked ? MEMO_DONE : MEMO_LINE) + text;
        if (before < 0) {
            // 친구가 먼저 눌렀으면 이미 바라던 대로다
            if (lines.contains(after)) return board(tripId);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "그사이 메모에서 바뀐 줄이에요");
        }
        lines.set(before, after);
        return writeMemoLines(tripId, plan, lines);
    }

    private static List<String> memoLines(ShoppingPlan plan) {
        if (plan.getMemo().isEmpty()) return new ArrayList<>();
        return plan.getMemo().lines().map(String::strip).collect(Collectors.toCollection(ArrayList::new));
    }

    private static boolean isMemoItem(String line) {
        return line.startsWith(MEMO_LINE) || line.startsWith(MEMO_DONE);
    }

    private ShoppingDto.Board writeMemoLines(Long tripId, ShoppingPlan plan, List<String> lines) {
        var memo = String.join("\n", lines);
        if (memo.length() > ShoppingPlan.MAX_MEMO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "메모가 가득 찼어요");
        }
        plan.writeMemo(memo);
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 기본 목록에서 우리 방에 필요 없는 줄 빼기. 누구나 빼고 누구나 다시 넣는다. 누가 맡은 줄은 못 뺀다(쓴 돈이 사라지지 않게)
    @Transactional
    public ShoppingDto.Board removeItem(Long tripId, ShoppingItem item) {
        var trip = lockTrip(tripId);
        if (claimRepository.findByTripIdAndItem(tripId, item).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "누가 맡은 건 삭제할 수 없어요");
        }
        var plan = planOf(trip);
        plan.remove(item);
        plan.uncheck(item);
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    @Transactional
    public ShoppingDto.Board restoreItem(Long tripId, ShoppingItem item) {
        lockTrip(tripId);
        planRepository.findByTripId(tripId).ifPresent(plan -> plan.restore(item));
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 담았어요·챙겼어요. 아무도 안 맡은 챙겨 갈 것이면 누른 사람이 맡은 것이다
    @Transactional
    public ShoppingDto.Board checkItem(Long tripId, Member me, ShoppingItem item, boolean checked) {
        var plan = planOf(lockTrip(tripId));
        if (checked) plan.check(item);
        else plan.uncheck(item);
        if (checked && item.isBring() && claimRepository.findByTripIdAndItem(tripId, item).isEmpty()) {
            return claim(tripId, me, item, new ShoppingDto.ClaimRequest(null));
        }
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    @Transactional
    public ShoppingDto.Board checkExtra(Long tripId, Member me, Long extraId, boolean checked) {
        lockTrip(tripId);
        var extra = findExtra(tripId, extraId);
        extra.check(checked);
        if (checked && extra.isBring() && extra.getBuyer() == null) extra.claim(me, null);
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    private ShoppingPlan planOf(Trip trip) {
        return planRepository.findByTripId(trip.getId())
                .orElseGet(() -> planRepository.save(new ShoppingPlan(trip)));
    }

    // 같은 방 장보기는 차례로 바꾼다. 한 사람이 빼는 순간 다른 사람이 맡거나, 둘이 같은 것을 더하지 않게
    private Trip lockTrip(Long tripId) {
        return tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // "내가 살게". 처음 누르면 맡고, 내가 맡은 줄이면 쓴 돈만 고친다. 남이 맡은 줄이면 409(누가 사는지는 화면이 보여 준다)
    @Transactional
    public ShoppingDto.Board claim(Long tripId, Member me, ShoppingItem item, ShoppingDto.ClaimRequest req) {
        var trip = lockTrip(tripId);
        var claim = claimRepository.findByTripIdAndItem(tripId, item).orElse(null);
        if (claim != null) {
            if (!claim.getMember().getId().equals(me.getId())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            claim.changeAmount(req.amount());
        } else {
            claimRepository.save(new ShoppingClaim(trip, item, me, req.amount()));
            // 막 뺀 줄이라도 사겠다는 사람이 있으면 목록에 다시 넣는다
            planRepository.findByTripId(tripId).ifPresent(plan -> plan.restore(item));
        }
        if (req.amount() != null) events.publishEvent(new TodoDone(tripId, me.getId(), Nudge.Kind.SHOPPING));
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 맡은 걸 내려놓는다. 맡은 사람 본인이나 방장만
    @Transactional
    public ShoppingDto.Board release(Long tripId, Member me, ShoppingItem item) {
        var claim = claimRepository.findByTripIdAndItem(tripId, item)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var allowed = me.isHost() || claim.getMember().getId().equals(me.getId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        claimRepository.delete(claim);
        planRepository.findByTripId(tripId).ifPresent(plan -> plan.uncheck(item));
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 직접 줄 더하기. 방 사람 누구나. 이름 앞뒤 빈칸은 떼고, 양은 비워도 된다. 목록에 이미 있는 이름이면 409
    @Transactional
    public ShoppingDto.Board addExtra(Long tripId, Member me, ShoppingDto.ExtraRequest req) {
        var trip = lockTrip(tripId);
        var now = board(tripId);
        if (now.extras().size() >= MAX_EXTRAS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "직접 더하는 건 " + MAX_EXTRAS + "개까지예요");
        }
        var label = req.label().strip();
        var mine = Boolean.TRUE.equals(req.mine());

        // 전에 뺀 기본 줄과 같은 이름이면 새 줄 대신 그 줄을 다시 넣는다(양이 저절로 세진다)
        var removed = now.removed().stream().filter(item -> item.label().equalsIgnoreCase(label)).findFirst();
        if (removed.isPresent()) {
            var item = removed.get().key();
            return mine ? claim(tripId, me, item, new ShoppingDto.ClaimRequest(null)) : restoreItem(tripId, item);
        }
        var labels = Stream.concat(now.items().stream().map(ShoppingDto.Item::label),
                now.extras().stream().map(ShoppingDto.Extra::label));
        if (labels.anyMatch(label::equalsIgnoreCase)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 목록에 있어요");
        }
        var quantity = req.quantity() == null || req.quantity().isBlank() ? null : req.quantity().strip();
        var extra = extraRepository.save(new ShoppingExtra(trip, label, quantity, req.bring(), me));
        if (mine) extra.claim(me, null);
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 직접 더한 줄의 "내가 살게"와 쓴 돈. 정해진 줄(claim)과 같은 규칙: 남이 맡은 줄이면 409
    @Transactional
    public ShoppingDto.Board claimExtra(Long tripId, Member me, Long extraId, ShoppingDto.ClaimRequest req) {
        var extra = findExtra(tripId, extraId);
        if (extra.getBuyer() != null && !extra.getBuyer().getId().equals(me.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        extra.claim(me, req.amount());
        if (req.amount() != null) events.publishEvent(new TodoDone(tripId, me.getId(), Nudge.Kind.SHOPPING));
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 맡은 걸 내려놓는다. 맡은 사람 본인이나 방장만
    @Transactional
    public ShoppingDto.Board releaseExtra(Long tripId, Member me, Long extraId) {
        var extra = findExtra(tripId, extraId);
        if (extra.getBuyer() == null) return board(tripId);
        var allowed = me.isHost() || extra.getBuyer().getId().equals(me.getId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        extra.release();
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 줄 빼기. 더한 사람이나 방장만. 누가 맡은 줄은 먼저 내려놓아야 뺀다(쓴 돈이 정산에서 말없이 사라지지 않게)
    @Transactional
    public ShoppingDto.Board removeExtra(Long tripId, Member me, Long extraId) {
        var extra = findExtra(tripId, extraId);
        var allowed = me.isHost() || extra.getAddedBy().getId().equals(me.getId());
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (extra.getBuyer() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "누가 맡은 건 삭제할 수 없어요");
        extraRepository.delete(extra);
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    private ShoppingExtra findExtra(Long tripId, Long extraId) {
        return extraRepository.findByIdAndTripId(extraId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        extraRepository.deleteAll(extraRepository.findByTripIdOrderById(e.tripId()));
        claimRepository.deleteAll(claimRepository.findByTripId(e.tripId()));
        planRepository.findByTripId(e.tripId()).ifPresent(planRepository::delete);
    }

    // 방을 나간 사람이 "내가 살게"만 하고 아직 안 산 줄은 다시 빈 줄로(남아 있으면 아무도 안 산다).
    // 이미 사서 금액을 적은 줄은 남긴다. 그 돈은 정산에서 나간 사람이 돌려받아야 한다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        claimRepository.findByMemberId(e.memberId()).stream()
                .filter(c -> c.getAmount() == null || c.getAmount() == 0)
                .forEach(claimRepository::delete);
        extraRepository.findByBuyerId(e.memberId()).stream()
                .filter(extra -> extra.getAmount() == null || extra.getAmount() == 0)
                .forEach(ShoppingExtra::release);
    }

    private static ShoppingDto.Extra extraOf(ShoppingExtra extra) {
        var buyer = extra.getBuyer();
        Long buyerId = null;
        String buyerName = null;
        if (buyer != null) {
            buyerId = buyer.getId();
            buyerName = buyer.getName();
        }
        return new ShoppingDto.Extra(extra.getId(), extra.getLabel(), EXTRA_GROUP, extra.getQuantity(),
                buyerId, buyerName, extra.getAmount(), extra.isBring(), extra.isChecked(), extra.getAddedBy().getId());
    }

    // 아무도 안 맡은 줄은 산 사람·쓴 돈이 비어 있다
    private static ShoppingDto.Item itemOf(ShoppingItem item, String quantity, ShoppingClaim claim,
            boolean checked) {
        if (claim == null) {
            return new ShoppingDto.Item(item, item.getLabel(), item.getGroup(), quantity,
                    null, null, null, item.isBring(), checked);
        }
        var buyer = claim.getMember();
        return new ShoppingDto.Item(item, item.getLabel(), item.getGroup(), quantity,
                buyer.getId(), buyer.getName(), claim.getAmount(), item.isBring(), checked);
    }
}
