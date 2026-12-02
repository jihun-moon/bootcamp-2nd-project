package com.tripmate.service;

import com.tripmate.component.LinkPreview;
import com.tripmate.component.ShareText;
import com.tripmate.dto.StayDto;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Member;
import com.tripmate.entity.Stay;
import com.tripmate.entity.SurveyAnswer;
import com.tripmate.entity.Vote;
import com.tripmate.repository.StayRepository;
import com.tripmate.repository.SurveyAnswerRepository;
import com.tripmate.repository.TripRepository;
import com.tripmate.repository.VoteRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class StayService {

    // 숙소마다 서버가 바깥 페이지를 한 번 읽고 보드는 숙소를 전부 읽는다. 끝없이 늘지 않게 막는다
    private static final int MAX_STAYS = 30;

    private final TripRepository tripRepository;
    private final StayRepository stayRepository;
    private final VoteRepository voteRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final LinkPreview linkPreview;
    private final ApplicationEventPublisher events;

    public StayService(TripRepository tripRepository, StayRepository stayRepository, VoteRepository voteRepository,
                       SurveyAnswerRepository surveyAnswerRepository, LinkPreview linkPreview,
                       ApplicationEventPublisher events) {
        this.tripRepository = tripRepository;
        this.stayRepository = stayRepository;
        this.voteRepository = voteRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.linkPreview = linkPreview;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public StayDto.Board board(Long tripId) {
        var surveys = surveyAnswerRepository.findByMemberTripId(tripId);
        var voterIdsByStay = voteRepository.findByStayTripId(tripId).stream().collect(Collectors.groupingBy(
                v -> v.getStay().getId(), Collectors.mapping(v -> v.getMember().getId(), Collectors.toList())));
        var stays = stayRepository.findByTripIdOrderById(tripId).stream()
                .map(s -> StayDto.StayView.of(s, voterIdsByStay.getOrDefault(s.getId(), List.of())))
                .toList();
        var amenities = Arrays.stream(Amenity.values()).map(a -> new StayDto.AmenityView(a, a.getLabel())).toList();
        return new StayDto.Board(amenities, preferences(surveys), surveys.size(), stays);
    }

    // 링크 미리보기(최대 5초)를 DB 트랜잭션 밖에서 먼저 한다. 안에서 하면 그동안 커넥션을 붙잡는다
    public StayDto.StayView add(Long tripId, Member member, StayDto.CreateRequest req) {
        if (stayRepository.countByTripId(tripId) >= MAX_STAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숙소는 " + MAX_STAYS + "개까지 올릴 수 있어요");
        }
        var shared = ShareText.of(req.url());
        var preview = linkPreview.fetch(shared.url());
        var title = firstNonBlank(req.title(), preview.title(), shared.name(), hostOf(shared.url()));
        var imageUrl = httpsImage(preview.imageUrl());
        // 가격 칸을 비우고 올렸으면(미리보기 전에 눌렀으면) 링크가 알려 준 값을 쓴다
        var price = (req.price() != null) ? req.price() : preview.price();
        var amenities = (req.amenities() == null) ? EnumSet.noneOf(Amenity.class) : req.amenities();

        var trip = tripRepository.getReferenceById(tripId);
        var stay = stayRepository.save(new Stay(trip, member, title, shared.url(), imageUrl, price, amenities));
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
        return StayDto.StayView.of(stay, List.of());
    }

    // 링크를 붙여 넣자마자 이름·사진과 소개 글에서 찾은 조건을 돌려준다. 사람은 칠해진 조건이 맞는지만 보고 올린다
    public StayDto.Preview preview(StayDto.PreviewRequest req) {
        var shared = ShareText.of(req.url());
        var preview = linkPreview.fetch(shared.url());
        var imageUrl = httpsImage(preview.imageUrl());
        var title = (preview.title() != null) ? preview.title() : shared.name();
        var text = Objects.toString(title, "") + " " + Objects.toString(preview.description(), "");
        return new StayDto.Preview(title, imageUrl, preview.price(), Amenity.guess(text));
    }

    // 숙소를 올린 본인만 조건을 고칠 수 있다
    @Transactional
    public StayDto.StayView update(Long tripId, Member me, Long stayId, StayDto.UpdateRequest req) {
        var stay = requireOwnStay(tripId, me, stayId);
        stay.updateAmenities(req.amenities());
        var voterIds = voteRepository.findByStayId(stayId).stream()
                .map(v -> v.getMember().getId())
                .toList();
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
        return StayDto.StayView.of(stay, voterIds);
    }

    // 숙소를 지우면 그 숙소에 던진 표도 같이 지운다. 올린 본인만 지울 수 있다
    @Transactional
    public void delete(Long tripId, Member me, Long stayId) {
        var stay = requireOwnStay(tripId, me, stayId);
        voteRepository.deleteByStayId(stayId);
        stayRepository.delete(stay);
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    // 한 사람 한 표라 다시 보내면 표를 옮긴다. stayId 가 null 이면 표 취소
    @Transactional
    public void vote(Long tripId, Member member, StayDto.VoteRequest req) {
        var current = voteRepository.findByMemberId(member.getId());
        if (req.stayId() == null) {
            current.ifPresent(voteRepository::delete);
        } else {
            var stay = stayRepository.findByIdAndTripId(req.stayId(), tripId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            current.ifPresentOrElse(vote -> vote.changeTo(stay), () -> voteRepository.save(new Vote(member, stay)));
        }
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        voteRepository.deleteAll(voteRepository.findByStayTripId(e.tripId()));
        stayRepository.deleteAll(stayRepository.findByTripIdOrderById(e.tripId()));
    }

    // 방을 나간 사람의 표는 지운다. 올린 숙소에는 다른 사람 표가 있을 수 있어 남기고 올린 사람 칸만 비운다
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        voteRepository.findByMemberId(e.memberId()).ifPresent(voteRepository::delete);
        stayRepository.findByAddedById(e.memberId()).forEach(Stay::forgetAddedBy);
    }

    private Stay requireOwnStay(Long tripId, Member me, Long stayId) {
        var stay = stayRepository.findByIdAndTripId(stayId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!stay.isAddedBy(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return stay;
    }

    // 조건마다 설문 점수의 평균과 가장 낮은 점수. 아무도 답하지 않은 조건은 뺀다
    private static Map<Amenity, StayDto.Preference> preferences(List<SurveyAnswer> surveys) {
        var preferences = new EnumMap<Amenity, StayDto.Preference>(Amenity.class);
        for (var amenity : Amenity.values()) {
            IntSummaryStatistics stats = surveys.stream()
                    .map(s -> s.getPreferences().get(amenity)).filter(Objects::nonNull)
                    .collect(Collectors.summarizingInt(Integer::intValue));
            if (stats.getCount() == 0) continue;
            // 소수 첫째 자리까지
            var average = Math.round(stats.getAverage() * 10) / 10.0;
            preferences.put(amenity, new StayDto.Preference(average, stats.getMin()));
        }
        return preferences;
    }

    // "https://a.com/|x" 처럼 \S+ 는 통과해도 URI 로는 안 읽히는 링크가 있다. 그때는 이름을 비워 "숙소"로 둔다
    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (var value : values) {
            if (value != null && !value.isBlank()) return value.strip();
        }
        return "숙소";
    }

    // 화면이 <img src> 에 그대로 넣으니 https 만 받는다. http 사진은 https 화면에서 막히고 오가는 길에 바뀔 수 있다.
    // 칼럼보다 긴 주소도 버린다
    private static String httpsImage(String url) {
        return (url != null && url.startsWith("https://") && url.length() <= Stay.MAX_URL) ? url : null;
    }
}
