package com.tripmate.service;

import com.tripmate.component.HourlyLimit;
import com.tripmate.component.KakaoTalkClient;
import com.tripmate.dto.NudgeDto;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.repository.MemberRepository;
import com.tripmate.repository.NudgeRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// 콕 찌르기. 글을 복사해 단톡방에 붙여 넣지 않아도 된다. 누르면 찔린 사람의 방 화면 맨 위에 바로 뜨고
// (화면을 열어 둔 사람은 실시간으로), 카톡 보내기를 켠 사람이 찌르면 진짜 카톡도 간다(KakaoTalkClient)
@Service
public class NudgeService {

    // 같은 사람을 같은 일로 한 시간에 한 번만. 여럿이 같이 눌러도 한 사람 화면에 똑같은 줄이 쌓이지 않게
    private static final Duration AGAIN_AFTER = Duration.ofHours(1);
    // 사흘 지난 콕은 안 보인다. 그사이 한 일이면 지난 말이다
    private static final Duration SHOW_FOR = Duration.ofDays(3);
    // 소식은 몇 번이고 다시 보낼 수 있어 친구 휴대폰이 끝없이 울릴 수 있다. 한 사람이 한 시간에 누르는 수를 묶는다
    private static final int SENDS_PER_HOUR = 60;

    private final NudgeRepository nudgeRepository;
    private final MemberRepository memberRepository;
    private final TripRepository tripRepository;
    private final ApplicationEventPublisher events;
    private final KakaoTalkClient kakaoTalk;
    private final TransactionTemplate transaction;
    private final String siteUrl;
    private final HourlyLimit sends = new HourlyLimit();

    // 저장한 콕. waiting 은 아직 카톡으로 안 간 것: 받을 사람 loginId → 콕 id
    private record Saved(int sent, int skipped, String tripTitle, Map<String, Long> waiting) {
    }

    public NudgeService(NudgeRepository nudgeRepository, MemberRepository memberRepository,
                        TripRepository tripRepository, ApplicationEventPublisher events,
                        KakaoTalkClient kakaoTalk, TransactionTemplate transaction,
                        @Value("${tripmate.site-url}") String siteUrl) {
        this.nudgeRepository = nudgeRepository;
        this.memberRepository = memberRepository;
        this.tripRepository = tripRepository;
        this.events = events;
        this.kakaoTalk = kakaoTalk;
        this.transaction = transaction;
        this.siteUrl = siteUrl;
    }

    // 카카오 답을 기다리는 동안 DB 연결을 붙잡지 않게 저장을 먼저 끝내고 보낸다
    public NudgeDto.SendResult send(Long tripId, Member me, NudgeDto.SendRequest req, Instant now) {
        // 방 자리가 아니라 계정으로 센다. 방을 여럿 만들어 같은 친구에게 끝없이 보내지 못하게
        sends.count("user:" + me.getUser().getId(), SENDS_PER_HOUR, "알림을 너무 자주 보냈어요");
        var saved = transaction.execute(status -> save(tripId, me, req, now));
        var talk = kakaoTalk.isAvailable() ? talk(tripId, me, req, saved) : null;
        return new NudgeDto.SendResult(saved.sent(), saved.skipped(), talk);
    }

    // 나, 이름만 넣은 사람(앱을 안 연다), 나간 사람, 다른 방 사람은 건너뛴다.
    // 소식은 한 시간 안에 또 보내도 새것으로 바꾼다(날짜를 다시 정하면 다시 알려야 한다)
    private Saved save(Long tripId, Member me, NudgeDto.SendRequest req, Instant now) {
        // 둘이 같은 순간에 찔러도 한 시간에 한 번만 가게 차례로 센다
        var trip = tripRepository.lockById(tripId).orElseThrow();
        var recent = nudgeRepository.findByTripIdAndKindAndCreatedAtAfter(tripId, req.kind(), now.minus(AGAIN_AFTER))
                .stream().collect(Collectors.toMap(nudge -> nudge.getTarget().getId(), nudge -> nudge, (a, b) -> a));
        var sent = 0;
        var skipped = 0;
        var waiting = new HashMap<String, Long>();
        for (var target : memberRepository.findByTripIdAndIdIn(tripId, req.memberIds())) {
            if (!canReceive(target, me)) continue;
            var nudge = recent.get(target.getId());
            if (nudge != null && req.kind().isNews()) {
                nudgeRepository.delete(nudge);
                nudge = null;
            }
            if (nudge == null) {
                nudge = nudgeRepository.save(new Nudge(trip, target, req.kind(), me.getName(), now));
                sent++;
            } else {
                skipped++;
            }
            var appOnly = req.appOnlyIds() != null && req.appOnlyIds().contains(target.getId());
            if (!appOnly && !nudge.isTalked()) waiting.put(target.getUser().getLoginId(), nudge.getId());
        }
        if (sent > 0) events.publishEvent(new TripChanged(tripId, TripChanged.NUDGES));
        return new Saved(sent, skipped, trip.getTitle(), waiting);
    }

    // 앱 안의 콕은 이미 저장됐다. 카톡이 안 가도(친구가 아님, 한도) 콕은 그대로 남는다
    private NudgeDto.TalkResult talk(Long tripId, Member me, NudgeDto.SendRequest req, Saved saved) {
        // 요청에 적힌 주소(Host)로 짓지 않는다. 꾸며 보낸 주소가 친구 카톡의 단추에 실릴 수 있다
        var url = siteUrl + "/trips/" + tripId + req.kind().getPath();
        var delivered = kakaoTalk.send(saved.waiting().keySet(), talkText(me, req, saved), url).orElse(null);
        if (delivered == null) return new NudgeDto.TalkResult(false, 0);

        var talkedIds = delivered.stream().map(saved.waiting()::get).toList();
        transaction.executeWithoutResult(status ->
                nudgeRepository.findAllById(talkedIds).forEach(Nudge::markTalked));
        return new NudgeDto.TalkResult(true, delivered.size());
    }

    private static String talkText(Member me, NudgeDto.SendRequest req, Saved saved) {
        if (req.talkText() == null || req.talkText().isBlank()) {
            var label = req.kind().getLabel();
            var what = req.kind().isNews() ? label + "." : "콕! " + label + " 남았어요.";
            return "[%s] %s 님이 %s".formatted(saved.tripTitle(), me.getName(), what);
        }
        return req.talkText().strip();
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
    public void onTodoDone(TodoDone e) {
        var nudges = e.memberId() == null
                ? nudgeRepository.findByTripIdAndKind(e.tripId(), e.kind())
                : nudgeRepository.findByTargetIdAndKind(e.memberId(), e.kind());
        if (nudges.isEmpty()) return;
        nudgeRepository.deleteAll(nudges);
        events.publishEvent(new TripChanged(e.tripId(), TripChanged.NUDGES));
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
