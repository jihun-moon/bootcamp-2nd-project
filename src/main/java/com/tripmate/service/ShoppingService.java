package com.tripmate.service;

import com.tripmate.dto.ShoppingDto;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.ShoppingClaim;
import com.tripmate.entity.ShoppingExtra;
import com.tripmate.entity.ShoppingItem;
import com.tripmate.entity.ShoppingPlan;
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
import java.util.Arrays;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ShoppingService {

    // 직접 더한 줄은 방마다 30줄까지. 정해진 목록이 15줄이라 넉넉하고, 장난으로 수백 줄을 넣지 못하게
    private static final int MAX_EXTRAS = 30;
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

    // 장보기 판: 방 인원·날짜와 기준(술 마시는 사람, 1인 고기)으로 목록을 세고, 줄마다 누가 사는지와 쓴 돈을 붙인다
    @Transactional(readOnly = true)
    public ShoppingDto.Board board(Long tripId) {
        var trip = tripRepository.findWithMembersById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var people = trip.getMembers().size();
        // 날짜가 아직이면 1박으로 센다. 당일치기는 0박이라 아침(햇반·라면) 줄이 빠진다
        var nights = (trip.getStartDate() == null || trip.getEndDate() == null) ? 1
                : (int) Math.max(0, ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()));
        var plan = planRepository.findByTripId(tripId);
        // 방장이 따로 정하지 않았으면 각자 고른 "술 마셔요"로 센다
        var drinking = (int) trip.getMembers().stream().filter(Member::drinks).count();
        var drinkers = Math.min(people, plan.map(ShoppingPlan::getDrinkers).orElse(drinking));
        var meatGrams = plan.map(ShoppingPlan::getMeatGrams).orElse(ShoppingPlan.DEFAULT_MEAT_GRAMS);

        var claimByItem = claimRepository.findByTripId(tripId).stream()
                .collect(Collectors.toMap(ShoppingClaim::getItem, Function.identity()));
        var items = Arrays.stream(ShoppingItem.values())
                .filter(item -> item.needed(drinkers, nights))
                .map(item -> itemOf(item, item.quantity(people, drinkers, nights, meatGrams), claimByItem.get(item)))
                .toList();
        var extras = extraRepository.findByTripIdOrderById(tripId).stream().map(ShoppingService::extraOf).toList();
        var spent = claimByItem.values().stream().mapToInt(c -> c.getAmount() == null ? 0 : c.getAmount()).sum()
                + extras.stream().mapToInt(e -> e.amount() == null ? 0 : e.amount()).sum();
        var perPerson = people == 0 ? 0 : Money.roundUpToHundred(spent / (double) people);
        return new ShoppingDto.Board(people, nights, drinkers, meatGrams, items, extras, spent, perPerson);
    }

    @Transactional
    public ShoppingDto.Board savePlan(Long tripId, ShoppingDto.PlanRequest req) {
        var plan = planRepository.findByTripId(tripId)
                .orElseGet(() -> planRepository.save(new ShoppingPlan(tripRepository.getReferenceById(tripId))));
        plan.change(req.drinkers(), req.meatGrams());
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // "내가 살게". 처음 누르면 맡고, 내가 맡은 줄이면 쓴 돈만 고친다. 남이 맡은 줄이면 409(누가 사는지는 화면이 보여 준다)
    @Transactional
    public ShoppingDto.Board claim(Long tripId, Member me, ShoppingItem item, ShoppingDto.ClaimRequest req) {
        var claim = claimRepository.findByTripIdAndItem(tripId, item).orElse(null);
        if (claim != null) {
            if (!claim.getMember().getId().equals(me.getId())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            claim.changeAmount(req.amount());
        } else {
            claimRepository.save(new ShoppingClaim(tripRepository.getReferenceById(tripId), item, me, req.amount()));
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
        events.publishEvent(new TripChanged(tripId, TripChanged.SHOPPING));
        return board(tripId);
    }

    // 직접 줄 더하기. 방 사람 누구나. 이름 앞뒤 빈칸은 떼고, 양은 비워도 된다
    @Transactional
    public ShoppingDto.Board addExtra(Long tripId, Member me, ShoppingDto.ExtraRequest req) {
        if (extraRepository.countByTripId(tripId) >= MAX_EXTRAS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "직접 더하는 건 " + MAX_EXTRAS + "개까지예요");
        }
        var quantity = req.quantity() == null || req.quantity().isBlank() ? null : req.quantity().strip();
        var extra = extraRepository.save(new ShoppingExtra(tripRepository.getReferenceById(tripId),
                req.label().strip(), quantity, req.bring(), me));
        if (Boolean.TRUE.equals(req.mine())) extra.claim(me, null);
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
        if (extra.getBuyer() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "누가 맡은 건 못 빼요");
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
                buyerId, buyerName, extra.getAmount(), extra.isBring(), extra.getAddedBy().getId());
    }

    // 아무도 안 맡은 줄은 산 사람·쓴 돈이 비어 있다
    private static ShoppingDto.Item itemOf(ShoppingItem item, String quantity, ShoppingClaim claim) {
        if (claim == null) {
            return new ShoppingDto.Item(item, item.getLabel(), item.getGroup(), quantity,
                    null, null, null, item.isBring());
        }
        var buyer = claim.getMember();
        return new ShoppingDto.Item(item, item.getLabel(), item.getGroup(), quantity,
                buyer.getId(), buyer.getName(), claim.getAmount(), item.isBring());
    }
}
