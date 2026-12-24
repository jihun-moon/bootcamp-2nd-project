package com.tripmate.service;

import com.tripmate.dto.NudgeDto;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.NudgeRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

// 콕 찌르기. 글을 복사해 단톡방에 붙여 넣지 않아도 된다. 누르면 찔린 사람의 방 화면 맨 위에 바로 뜨고
// (화면을 열어 둔 사람은 실시간으로), 앱을 안 여는 친구에게만 단톡 글을 따로 보낸다
@Service
public class NudgeService {

    // 같은 사람을 같은 일로 한 시간에 한 번만. 여럿이 같이 눌러도 한 사람 화면에 똑같은 줄이 쌓이지 않게
    private static final Duration AGAIN_AFTER = Duration.ofHours(1);
    // 사흘 지난 콕은 안 보인다. 그사이 한 일이면 지난 말이다
    private static final Duration SHOW_FOR = Duration.ofDays(3);

    private final NudgeRepository nudgeRepository;
    private final MemberRepository memberRepository;
    private final TripRepository tripRepository;
    private final ApplicationEventPublisher events;

    public NudgeService(NudgeRepository nudgeRepository, MemberRepository memberRepository,
                        TripRepository tripRepository, ApplicationEventPublisher events) {
        this.nudgeRepository = nudgeRepository;
        this.memberRepository = memberRepository;
        this.tripRepository = tripRepository;
        this.events = events;
    }

    // 나, 이름만 넣은 사람(앱을 안 연다), 나간 사람, 다른 방 사람은 건너뛴다
    @Transactional
    public NudgeDto.SendResult send(Long tripId, Member me, NudgeDto.SendRequest req, Instant now) {
        var trip = tripRepository.getReferenceById(tripId);
        var recent = nudgeRepository.findByTripIdAndKindAndCreatedAtAfter(tripId, req.kind(), now.minus(AGAIN_AFTER));
        var recentIds = recent.stream().map(nudge -> nudge.getTarget().getId()).collect(Collectors.toSet());
        var sent = 0;
        var skipped = 0;
        for (var target : memberRepository.findByTripIdAndIdIn(tripId, req.memberIds())) {
            if (!canReceive(target, me)) continue;
            if (recentIds.contains(target.getId())) {
                skipped++;
                continue;
            }
            nudgeRepository.save(new Nudge(trip, target, req.kind(), me.getName(), now));
            sent++;
        }
        if (sent > 0) events.publishEvent(new TripChanged(tripId, TripChanged.NUDGES));
        return new NudgeDto.SendResult(sent, skipped);
    }

    private static boolean canReceive(Member target, Member me) {
        return !target.getId().equals(me.getId()) && !target.isNameOnly() && !target.isDeparted() && !target.isKicked();
    }

    @Transactional(readOnly = true)
    public List<NudgeDto.View> mine(Member me, Instant now) {
        return nudgeRepository.findByTargetIdAndCreatedAtAfterOrderByIdDesc(me.getId(), now.minus(SHOW_FOR)).stream()
                .map(NudgeDto.View::of)
                .toList();
    }

    // 닫기나 "바로 하기"를 누르면 같은 일로 받은 콕을 다 지운다(민지·도윤이 둘 다 찔렀어도 한 번에)
    @Transactional
    public void dismiss(Member me, Long nudgeId) {
        var nudge = nudgeRepository.findByIdAndTargetId(nudgeId, me.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        nudgeRepository.deleteAll(nudgeRepository.findByTargetIdAndKind(me.getId(), nudge.getKind()));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        nudgeRepository.deleteAll(nudgeRepository.findByTripId(e.tripId()));
    }

    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        nudgeRepository.deleteAll(nudgeRepository.findByTargetId(e.memberId()));
    }
}
