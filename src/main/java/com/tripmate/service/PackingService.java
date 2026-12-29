package com.tripmate.service;

import com.tripmate.dto.PackingDto;
import com.tripmate.entity.Member;
import com.tripmate.entity.PackingItem;
import com.tripmate.entity.Trip;
import com.tripmate.repository.PackingItemRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.Stream;

// 내 짐. 같이 쓸 것(장보기 화면의 챙겨 갈 것)과 달리 각자 자기 목록만 보고 고친다
@Service
public class PackingService {

    private static final int MAX_ITEMS = 40;
    private static final List<String> DAY_TRIP = List.of("신분증", "휴대폰 충전기", "보조 배터리", "먹는 약");
    private static final List<String> OVERNIGHT = List.of("갈아입을 옷", "속옷·양말", "잠옷", "칫솔·치약",
            "세면도구", "수건");

    private final PackingItemRepository packingItemRepository;
    private final TripRepository tripRepository;

    public PackingService(PackingItemRepository packingItemRepository, TripRepository tripRepository) {
        this.packingItemRepository = packingItemRepository;
        this.tripRepository = tripRepository;
    }

    // 처음 열면 기본 목록을 넣어 준다. 두 창에서 같이 열어도 한 번만 들어가게 방을 잠근다
    @Transactional
    public List<PackingDto.Item> items(Long tripId, Member me) {
        var items = packingItemRepository.findByMemberIdOrderById(me.getId());
        if (items.isEmpty()) {
            var trip = lockTrip(tripId);
            items = packingItemRepository.findByMemberIdOrderById(me.getId());
            if (items.isEmpty()) items = packingItemRepository.saveAll(defaultsFor(trip, me));
        }
        return items.stream().map(PackingDto.Item::from).toList();
    }

    private static List<PackingItem> defaultsFor(Trip trip, Member me) {
        var dayTrip = trip.getStartDate() != null && trip.getStartDate().equals(trip.getEndDate());
        var labels = dayTrip ? DAY_TRIP.stream() : Stream.concat(DAY_TRIP.stream(), OVERNIGHT.stream());
        return labels.map(label -> new PackingItem(me, label)).toList();
    }

    @Transactional
    public List<PackingDto.Item> add(Long tripId, Member me, PackingDto.AddRequest req) {
        lockTrip(tripId);
        var items = items(tripId, me);
        var label = req.label().strip();
        if (items.size() >= MAX_ITEMS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "내 짐은 " + MAX_ITEMS + "개까지예요");
        }
        if (items.stream().anyMatch(item -> item.label().equalsIgnoreCase(label))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 목록에 있어요");
        }
        packingItemRepository.save(new PackingItem(me, label));
        return items(tripId, me);
    }

    @Transactional
    public void pack(Member me, Long itemId, boolean packed) {
        findMine(me, itemId).pack(packed);
    }

    @Transactional
    public void remove(Member me, Long itemId) {
        packingItemRepository.delete(findMine(me, itemId));
    }

    private PackingItem findMine(Member me, Long itemId) {
        return packingItemRepository.findByIdAndMemberId(itemId, me.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Trip lockTrip(Long tripId) {
        return tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        packingItemRepository.deleteAll(packingItemRepository.findByMemberIdOrderById(e.memberId()));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        packingItemRepository.deleteAll(packingItemRepository.findByMemberTripId(e.tripId()));
    }
}
