package com.tripmate.service;

import com.tripmate.component.ClaudeClient;
import com.tripmate.component.KakaoMapClient;
import com.tripmate.component.LinkPreview;
import com.tripmate.component.ShareText;
import com.tripmate.dto.StayDto;
import com.tripmate.entity.Amenity;
import com.tripmate.entity.Member;
import com.tripmate.entity.Nudge;
import com.tripmate.entity.Stay;
import com.tripmate.entity.StayType;
import com.tripmate.entity.SurveyAnswer;
import com.tripmate.entity.Trip;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class StayService {

    // 숙소마다 서버가 바깥 페이지를 한 번 읽고 보드는 숙소를 전부 읽는다. 끝없이 늘지 않게 막는다
    private static final int MUST_SCORE = 4;   // 이 점수부터 "없으면 아쉬워요"로 센다(화면 stays.js MUST_MIN_SCORE 와 같다)
    private static final int MAX_STAYS = 30;
    // 링크 읽기는 우리 서버가 바깥 사이트에 대신 접속하는 일이다. 한 방에서 한 시간에 이만큼까지만(붙여 넣기 몇 번이면 넉넉하다)
    private static final int LINK_READS_PER_HOUR = 60;
    // AI 가 읽은 1박 값이 이 밖이면 잘못 읽은 것으로 본다(1만 원 아래 쿠폰값, 천만 원 넘는 연 단위 값)
    private static final int AI_MIN_PRICE = 10_000;
    private static final int AI_MAX_PRICE = 10_000_000;
    private static final String AI_SYSTEM = """
            숙소 예약 페이지의 공개 소개 글을 읽고 두 가지만 찾는다.
            1. price: 1박 가격(원, 정수). 글에 숫자로 적힌 1박(또는 1실 1박) 값만. 여러 개면 가장 낮은 값. 없으면 0
            2. amenities: 글에 분명히 적힌 조건만 고른다. 짐작하지 않는다. 없으면 빈 목록
               DETACHED 독채·단독 건물, PRIVATE_BBQ 개별 바베큐, HEATED_POOL 온수풀(그냥 수영장은 아님),
               KARAOKE 노래방, ROOMS_3_PLUS 방 3개 이상, BATHS_2_PLUS 화장실 2개 이상, BARRIER_FREE 1층·엘리베이터
            글에 없는 것을 지어내면 친구들이 틀린 값으로 숙소를 고른다. 모르면 0 과 빈 목록이 맞다.
            """;

    private final TripRepository tripRepository;
    private final StayRepository stayRepository;
    private final VoteRepository voteRepository;
    private final SurveyAnswerRepository surveyAnswerRepository;
    private final LinkPreview linkPreview;
    private final KakaoMapClient kakaoMapClient;
    private final ClaudeClient claude;
    private final JsonMapper jsonMapper;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Map<Long, Deque<Instant>> recentLinkReads = new ConcurrentHashMap<>();

    public StayService(TripRepository tripRepository, StayRepository stayRepository, VoteRepository voteRepository,
                       SurveyAnswerRepository surveyAnswerRepository, LinkPreview linkPreview,
                       KakaoMapClient kakaoMapClient, ClaudeClient claude, JsonMapper jsonMapper,
                       ApplicationEventPublisher events, TransactionTemplate transaction) {
        this.tripRepository = tripRepository;
        this.stayRepository = stayRepository;
        this.voteRepository = voteRepository;
        this.surveyAnswerRepository = surveyAnswerRepository;
        this.linkPreview = linkPreview;
        this.kakaoMapClient = kakaoMapClient;
        this.claude = claude;
        this.jsonMapper = jsonMapper;
        this.events = events;
        this.transaction = transaction;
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
        return new StayDto.Board(amenities, stayTypes(surveys), preferences(surveys), surveys.size(), stays);
    }

    // 링크 미리보기(최대 5초)를 DB 트랜잭션 밖에서 먼저 한다. 안에서 하면 그동안 커넥션을 붙잡는다
    public StayDto.StayView add(Long tripId, Member member, StayDto.CreateRequest req) {
        if (stayRepository.countByTripId(tripId) >= MAX_STAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숙소는 " + MAX_STAYS + "개까지 올릴 수 있어요");
        }
        var link = readLink(tripId, req.url(), req.title());
        var title = firstNonBlank(req.title(), link.title(), hostOf(link.url()));
        // 가격 칸을 비우고 올렸으면(미리보기 전에 눌렀으면) 링크가 알려 준 값을 쓴다
        var price = (req.price() != null) ? req.price() : link.price();
        var amenities = (req.amenities() == null) ? EnumSet.noneOf(Amenity.class) : req.amenities();

        // 둘이 같은 링크를 동시에 올려도 후보는 하나다. 표가 둘로 갈리지 않게
        return transaction.execute(status -> {
            var trip = tripRepository.lockById(tripId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            if (stayRepository.existsByTripIdAndUrl(tripId, link.url())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 올린 숙소예요");
            }
            var stay = new Stay(trip, member, title, link.url(), link.imageUrl(), price, amenities);
            stay.updateFee(price, req.basePeople(), req.extraPrice());
            stayRepository.save(stay);
            events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
            return StayDto.StayView.of(stay, List.of());
        });
    }

    // 링크를 붙여 넣자마자 이름·사진과 소개 글에서 찾은 조건을 돌려준다. 사람은 칠해진 조건이 맞는지만 보고 올린다.
    // 이름을 적은 뒤 다시 부르면(title) 미리보기를 막는 사이트라도 그 이름으로 사진을 찾는다
    // 낱말로 1박 값이나 조건을 못 찾았으면 AI 가 같은 소개 글을 읽고 빈 칸만 채운다(aiFilled). 올리기(add)는 사람이 본
    // 값을 그대로 받으니 AI 를 부르지 않는다
    public StayDto.Preview preview(Long tripId, Member me, StayDto.PreviewRequest req) {
        var link = readLink(tripId, req.url(), req.title());
        var filled = fillByAi(me, link);
        var aiFilled = filled != link;
        return new StayDto.Preview(filled.title(), filled.imageUrl(), filled.price(), filled.amenities(),
                filled.photoFromMap(), aiFilled);
    }

    // 소개 글이 있고 빈 칸이 있을 때만 부른다. AI 가 꺼져 있거나 실패하거나 한도(429)에 걸리면 낱말로 찾은 그대로 준다
    private LinkRead fillByAi(Member me, LinkRead link) {
        var missing = link.price() == null || link.amenities().isEmpty();
        if (!missing || link.hints() == null || !claude.enabled()) return link;
        try {
            var found = askAi(me, link.hints());
            var price = (link.price() != null) ? link.price() : found.price();
            var amenities = link.amenities().isEmpty() ? found.amenities() : link.amenities();
            if (Objects.equals(price, link.price()) && amenities.equals(link.amenities())) return link;
            return new LinkRead(link.url(), link.title(), link.imageUrl(), price, amenities, link.photoFromMap(),
                    link.hints());
        } catch (RestClientException | JacksonException | ResponseStatusException e) {
            return link;
        }
    }

    private record AiFound(Integer price, Set<Amenity> amenities) {
    }

    // -> { "price": 238000, "amenities": ["DETACHED", "PRIVATE_BBQ"] }
    private AiFound askAi(Member me, String hints) {
        var body = claude.newRequest(300, AI_SYSTEM);
        var output = body.putObject("output_config");
        output.put("effort", "low");
        var format = output.putObject("format");
        format.put("type", "json_schema");
        var names = Arrays.stream(Amenity.values())
                .map(amenity -> "\"" + amenity.name() + "\"")
                .collect(Collectors.joining(", "));
        format.set("schema", jsonMapper.readTree("""
                { "type": "object", "additionalProperties": false, "required": ["price", "amenities"],
                  "properties": { "price": { "type": "integer" },
                                  "amenities": { "type": "array", "items": { "type": "string", "enum": [%s] } } } }
                """.formatted(names)));
        var message = body.putArray("messages").addObject();
        message.put("role", "user");
        message.put("content", hints);

        var reply = claude.send(me, body);
        if (!"end_turn".equals(reply.path("stop_reason").asString())) return new AiFound(null, Set.of());
        var json = jsonMapper.readTree(ClaudeClient.textOf(reply));
        var amenities = EnumSet.noneOf(Amenity.class);
        for (var name : json.path("amenities")) {
            Arrays.stream(Amenity.values()).filter(a -> a.name().equals(name.asString())).forEach(amenities::add);
        }
        return new AiFound(checkedPrice(json.path("price").asInt(), hints), amenities);
    }

    // AI 가 글에 없는 값을 지어내지 않았는지 본다. "238,000원"·"238000"·"24만"처럼 적힌 숫자가 글에 있어야 받는다
    static Integer checkedPrice(int price, String hints) {
        if (price < AI_MIN_PRICE || price > AI_MAX_PRICE) return null;
        var digits = hints.replace(",", "");
        var manWon = (price % 10_000 == 0) ? (price / 10_000) + "만" : null;
        var written = digits.contains(String.valueOf(price)) || (manWon != null && digits.contains(manWon));
        return written ? price : null;
    }

    // 지난 한 시간 동안 이 방에서 링크를 읽거나 숙소를 찾은(StaySearchService) 횟수를 세고, 넘으면 429
    void countLinkRead(Long tripId) {
        var since = Instant.now().minus(Duration.ofHours(1));
        var times = recentLinkReads.computeIfAbsent(tripId, id -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(since)) times.pollFirst();
            if (times.size() >= LINK_READS_PER_HOUR) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "너무 자주 찾았어요. 잠시 뒤에 다시 해 주세요");
            }
            times.addLast(Instant.now());
        }
    }

    // 사이트마다 따로 맞추지 않고 어느 링크든 같은 차례로 채운다.
    //   이름  링크 페이지(구조화 데이터 → og 태그 → <title>) → 앱 공유 글의 이름 → 사람이 적은 이름
    //   사진  링크 페이지 → 없으면 그 이름으로 카카오맵 숙소를 찾아 대표 사진(지역이 맞고 이름이 겹칠 때만)
    //   조건  이름과 페이지의 소개 글·시설 목록에서 낱말로
    private LinkRead readLink(Long tripId, String pasted, String typedName) {
        countLinkRead(tripId);
        var shared = ShareText.of(pasted);
        var page = linkPreview.fetch(shared.url());
        var title = (page.title() != null) ? page.title() : shared.name();
        var imageUrl = httpsImage(page.imageUrl());

        var photoFromMap = false;
        var searchName = firstNonBlankOrNull(typedName, title);
        if (imageUrl == null && searchName != null) {
            var region = tripRepository.findById(tripId).map(Trip::getDestination).orElse(null);
            imageUrl = kakaoMapClient.findStay(searchName, region)
                    .map(stay -> httpsImage(linkPreview.fetch(stay.pageUrl()).imageUrl()))
                    .orElse(null);
            photoFromMap = imageUrl != null;
        }
        var guessText = Objects.toString(title, "") + " " + Objects.toString(page.hints(), "");
        return new LinkRead(shared.url(), title, imageUrl, page.price(), Amenity.guess(guessText), photoFromMap,
                page.hints());
    }

    // hints 는 페이지 소개 글. 저장하지 않고 조건 찾기와 AI 채우기에만 쓴다
    private record LinkRead(String url, String title, String imageUrl, Integer price, Set<Amenity> amenities,
            boolean photoFromMap, String hints) {
    }

    // 숙소를 올린 본인과 방장만 조건과 요금을 고칠 수 있다
    @Transactional
    public StayDto.StayView update(Long tripId, Member me, Long stayId, StayDto.UpdateRequest req) {
        var stay = requireOwnStay(tripId, me, stayId);
        if (req.amenities() != null) stay.updateAmenities(req.amenities());
        var fee = req.fee();
        if (fee != null) stay.updateFee(fee.price(), fee.basePeople(), fee.extraPrice());
        var voterIds = voteRepository.findByStayId(stayId).stream()
                .map(v -> v.getMember().getId())
                .toList();
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
        return StayDto.StayView.of(stay, voterIds);
    }

    // 체크인 시간·비밀번호는 예약한 사람이 알아서, 올린 사람과 방장만이 아니라 방 사람 누구나 적는다
    @Transactional
    public void writeMemo(Long tripId, Long stayId, StayDto.MemoRequest req) {
        tripRepository.lockById(tripId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var stay = stayRepository.findByIdAndTripId(stayId, tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // 물어보기로 적으면(append) 그사이 친구가 적은 메모를 덮지 않게 지금 메모 뒤에 붙인다
        var memo = req.memo();
        if (Boolean.TRUE.equals(req.append()) && stay.getMemo() != null) memo = stay.getMemo() + "\n" + memo;
        if (memo != null && memo.length() > StayDto.MAX_MEMO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메모는 " + StayDto.MAX_MEMO + "자까지예요");
        }
        stay.writeMemo(memo);
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    // 숙소를 지우면 그 숙소에 던진 표도 같이 지운다. 올린 본인과 방장만 지울 수 있다
    @Transactional
    public void delete(Long tripId, Member me, Long stayId) {
        var stay = requireOwnStay(tripId, me, stayId);
        voteRepository.deleteByStayId(stayId);
        if (stay.isChosen()) stay.getTrip().skipMart();
        stayRepository.delete(stay);
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    // 한 사람 한 표라 다시 보내면 표를 옮긴다. 방장이 숙소를 결정해 마감했으면 409 로 막는다
    @Transactional
    public void vote(Long tripId, Member member, StayDto.VoteRequest req) {
        if (stayRepository.existsByTripIdAndChosenTrue(tripId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        var current = voteRepository.findByMemberId(member.getId());
        if (req.stayId() == null) {
            current.ifPresent(voteRepository::delete);
        } else {
            var stay = stayRepository.findByIdAndTripId(req.stayId(), tripId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            current.ifPresentOrElse(vote -> vote.changeTo(stay), () -> voteRepository.save(new Vote(member, stay)));
            events.publishEvent(new TodoDone(tripId, member.getId(), Nudge.Kind.VOTE));
        }
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    // 방장이 숙소 하나를 최종 결정하면 투표가 마감된다. stayId 를 null 로 보내면 마감을 풀고 다시 투표받는다
    @Transactional
    public void choose(Long tripId, StayDto.ChooseRequest req) {
        Stay target = null;
        if (req.stayId() != null) {
            target = stayRepository.findByIdAndTripId(req.stayId(), tripId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        }
        for (var stay : stayRepository.findByTripIdOrderById(tripId)) {
            var chosen = target != null && stay.getId().equals(target.getId());
            // 다른 곳으로 가게 됐으면 전에 고른 마트는 길에서 벗어난다
            if (chosen != stay.isChosen()) stay.getTrip().skipMart();
            stay.choose(chosen);
        }
        if (target != null) events.publishEvent(new TodoDone(tripId, null, Nudge.Kind.VOTE));
        events.publishEvent(new TripChanged(tripId, TripChanged.STAYS));
    }

    @EventListener
    public void onTripDeleting(TripDeleting e) {
        voteRepository.deleteAll(voteRepository.findByStayTripId(e.tripId()));
        stayRepository.deleteAll(stayRepository.findByTripIdOrderById(e.tripId()));
        recentLinkReads.remove(e.tripId());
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
        // 올린 사람이 나가면 올린 사람 칸이 비어 아무도 못 고친다. 그래서 방장도 고치고 지울 수 있게 한다
        if (!stay.isAddedBy(me) && !me.isHost()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return stay;
    }

    // [{ "key": "PRIVATE_HOUSE", "label": "독채", "count": 5 }, ...]  많은 것부터, 같으면 설문에 나온 차례
    private static List<StayDto.StayTypeView> stayTypes(List<SurveyAnswer> surveys) {
        return Arrays.stream(StayType.values())
                .filter(type -> type != StayType.ANY)
                .map(type -> new StayDto.StayTypeView(type, type.getLabel(),
                        surveys.stream().filter(survey -> stayType(survey) == type).count()))
                .filter(type -> type.count() > 0)
                .sorted(Comparator.comparingLong(StayDto.StayTypeView::count).reversed())
                .toList();
    }

    // 종류를 묻기 전에 낸 설문은 "독채"를 꼭이라고 한 사람만 독채로 센다. 다시 설문하지 않아도 추천에 들어가게
    private static StayType stayType(SurveyAnswer survey) {
        if (survey.getStayType() != null) return survey.getStayType();
        var detached = survey.getPreferences().getOrDefault(Amenity.DETACHED, 0);
        return detached >= MUST_SCORE ? StayType.PRIVATE_HOUSE : null;
    }

    // 조건마다 설문 점수의 평균, 가장 낮은 점수, 꼭 원하는 사람 수. 아무도 답하지 않은 조건은 뺀다
    private static Map<Amenity, StayDto.Preference> preferences(List<SurveyAnswer> surveys) {
        var preferences = new EnumMap<Amenity, StayDto.Preference>(Amenity.class);
        for (var amenity : Amenity.values()) {
            var scores = surveys.stream().map(s -> s.getPreferences().get(amenity)).filter(Objects::nonNull).toList();
            IntSummaryStatistics stats = scores.stream().mapToInt(Integer::intValue).summaryStatistics();
            if (stats.getCount() == 0) continue;
            // 소수 첫째 자리까지
            var average = Math.round(stats.getAverage() * 10) / 10.0;
            var mustCount = scores.stream().filter(score -> score >= MUST_SCORE).count();
            preferences.put(amenity, new StayDto.Preference(average, stats.getMin(), mustCount));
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
        var found = firstNonBlankOrNull(values);
        return (found != null) ? found : "숙소";
    }

    private static String firstNonBlankOrNull(String... values) {
        for (var value : values) {
            if (value != null && !value.isBlank()) return value.strip();
        }
        return null;
    }

    // 화면이 <img src> 에 그대로 넣으니 https 만 받는다. http 사진은 https 화면에서 막히고 오가는 길에 바뀔 수 있다.
    // 칼럼보다 긴 주소도 버린다
    private static String httpsImage(String url) {
        return (url != null && url.startsWith("https://") && url.length() <= Stay.MAX_URL) ? url : null;
    }
}
