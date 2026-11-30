package com.tripmate.service.stay;

import com.tripmate.component.LinkPreview;
import com.tripmate.component.ShareText;
import com.tripmate.dto.StayDto;
import com.tripmate.entity.stay.Amenity;
import com.tripmate.entity.stay.Stay;
import com.tripmate.entity.stay.Vote;
import com.tripmate.entity.trip.Member;
import com.tripmate.repository.stay.StayRepository;
import com.tripmate.repository.stay.VoteRepository;
import com.tripmate.repository.survey.SurveyAnswerRepository;
import com.tripmate.repository.trip.TripRepository;
import com.tripmate.service.trip.MemberLeaving;
import com.tripmate.service.trip.TripChanged;
import com.tripmate.service.trip.TripDeleting;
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
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class StayService {

    private static final int MAX_STAYS = 30;
    private static final int MAX_URL = 2000;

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
        var preferences = new EnumMap<Amenity, StayDto.Preference>(Amenity.class);
        for (var amenity : Amenity.values()) {
            IntSummaryStatistics stats = surveys.stream()
                    .map(s -> s.getPreferences().get(amenity)).filter(Objects::nonNull)
                    .collect(Collectors.summarizingInt(Integer::intValue));
            if (stats.getCount() > 0) {
                preferences.put(amenity, new StayDto.Preference(Math.round(stats.getAverage() * 10) / 10.0, stats.getMin()));
            }
        }

        var voters = voteRepository.findByStayTripId(tripId).stream().collect(Collectors.groupingBy(
                v -> v.getStay().getId(), Collectors.mapping(v -> v.getMember().getId(), Collectors.toList())));
        var stays = stayRepository.findByTripIdOrderById(tripId).stream()
                .map(s -> StayDto.StayView.of(s, voters.getOrDefault(s.getId(), List.of())))
                .toList();
        var amenities = Arrays.stream(Amenity.values()).map(a -> new StayDto.AmenityView(a, a.getLabel())).toList();
        return new StayDto.Board(amenities, preferences, surveys.size(), stays);
    }

    // 링크 미리보기(최대 5초)를 DB 트랜잭션 밖에서 먼저 한다. 안에서 하면 그동안 커넥션을 붙잡는다
    public StayDto.StayView add(Long tripId, Member member, StayDto.CreateRequest req) {
        // 숙소마다 서버가 바깥 페이지를 한 번 읽고, 보드는 숙소를 전부 읽는다. 끝없이 늘지 않게 막는다
        if (stayRepository.countByTripId(tripId) >= MAX_STAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숙소는 " + MAX_STAYS + "개까지 올릴 수 있어요");
        }
        var shared = ShareText.of(req.url());
        var preview = linkPreview.fetch(shared.url());
        var title = firstNonBlank(req.title(), preview.title(), shared.name(), hostOf(shared.url()));
        var imageUrl = (preview.imageUrl() != null && preview.imageUrl().length() <= MAX_URL) ? preview.imageUrl() : null;
        var amenities = (req.amenities() == null) ? EnumSet.noneOf(Amenity.class) : req.amenities();

        var trip = tripRepository.getReferenceById(tripId);
        // 가격 칸을 비우고 올렸으면(미리보기 전에 눌렀으면) 링크가 알려 준 값을 쓴다
        var price = (req.price() != null) ? req.price() : preview.price();
        var stay = stayRepository.save(new Stay(trip, member, title, shared.url(), imageUrl, price, amenities));
        events.publishEvent(new TripChanged(tripId, "stays"));
        return StayDto.StayView.of(stay, List.of());
    }

    // 링크를 붙여 넣자마자 이름·사진과 소개 글에서 찾은 조건을 돌려준다. 사람은 칠해진 조건이 맞는지만 보고 올린다
    public StayDto.Preview preview(StayDto.PreviewRequest req) {
        var shared = ShareText.of(req.url());
        var preview = linkPreview.fetch(shared.url());
        var imageUrl = (preview.imageUrl() != null && preview.imageUrl().length() <= MAX_URL) ? preview.imageUrl() : null;
        var title = (preview.title() != null) ? preview.title() : shared.name();
        var text = Objects.toString(title, "") + " " + Objects.toString(preview.description(), "");
        return new StayDto.Preview(title, imageUrl, preview.price(), Amenity.guess(text));
    }

    // 한 사람 한 표라 다시 보내면 표를 옮긴다
    @Transactional
    public void vote(Long tripId, Member member, StayDto.VoteRequest req) {
        var stay = (req.stayId() == null) ? null : stayRepository.findByIdAndTripId(req.stayId(), tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var current = voteRepository.findByMemberId(member.getId());

        if (stay == null) {
            current.ifPresent(voteRepository::delete);
        } else if (current.isPresent()) {
            current.get().changeTo(stay);
        } else {
            voteRepository.save(new Vote(member, stay));
        }
        events.publishEvent(new TripChanged(tripId, "stays"));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        voteRepository.deleteAll(voteRepository.findByStayTripId(e.tripId()));
        stayRepository.deleteAll(stayRepository.findByTripIdOrderById(e.tripId()));
    }

    // 방을 나간 사람의 숙소 표는 지우고, 올린 숙소는 남긴다(올린 사람 칸만 비움)
    @EventListener
    public void onMemberLeaving(MemberLeaving e) {
        voteRepository.findByMemberId(e.memberId()).ifPresent(voteRepository::delete);
        stayRepository.findByAddedById(e.memberId()).forEach(Stay::forgetAddedBy);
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
        for (var v : values) if (v != null && !v.isBlank()) return v.strip();
        return "숙소";
    }
}
