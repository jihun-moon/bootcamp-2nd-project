package com.tripmate.entity;

import jakarta.persistence.*;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 한 사람당 한 장. 다시 하면 새로 만들지 않고 고친다
@Entity
public class SurveyAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    private Member member;

    @Enumerated(EnumType.STRING)
    private ActivityStyle activity;

    @Enumerated(EnumType.STRING)
    private PlanningStyle planning;

    private boolean hasCar;
    private boolean separateDeparture;

    // 차로 갈 때 출발하는 동네(예: 서울 마포구). 이동·회비 근거의 길찾기에 쓴다. 본인과 방장만 본다
    @Column(length = 30)
    private String departure;

    // 본인과 방장만 본다. 다른 사람에게 내보내는 응답에는 이 칸을 넣지 않는다
    private boolean mobilityLimited;

    @ElementCollection
    @CollectionTable(name = "survey_avoid")
    @Enumerated(EnumType.STRING)
    @Column(name = "chore")
    private Set<Chore> avoid = EnumSet.noneOf(Chore.class);

    // 하고 싶은 일(두 개까지). 성향보다 본인이 고른 것이 앞서게 매칭 점수를 크게 준다
    @ElementCollection
    @CollectionTable(name = "survey_want")
    @Enumerated(EnumType.STRING)
    @Column(name = "chore")
    private Set<Chore> want = EnumSet.noneOf(Chore.class);

    // 끌리는 숙소 종류. 당일치기 방이나 이 질문이 생기기 전에 낸 답은 비어 있다
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private StayType stayType;

    // 숙소 조건마다 1~5점. 그룹 차트의 평균·최솟값과 숙소 점수가 여기서 나온다
    @ElementCollection
    @CollectionTable(name = "survey_preference")
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyColumn(name = "amenity")
    @Column(name = "score")
    private Map<Amenity, Integer> preferences = new EnumMap<>(Amenity.class);

    // "이번 여행에서 꼭 하고 싶은 것" 한 줄(없어도 된다). 여행 유형과 방 비서가 읽는다
    @Column(length = 60)
    private String wish;

    // AI 가 지은 여행 유형. 화면을 열 때마다 새로 지으면 AI 비용이 나가서 한 번 지은 것을 두고 쓴다.
    // 설문을 다시 하거나 "다른 이름으로 다시 짓기"를 누를 때만 새로 짓는다. 태그는 줄바꿈으로 이어 둔다
    @Column(length = 20)
    private String typeName;
    @Column(length = 100)
    private String typeLine;
    @Column(length = 40)
    private String typeTags;

    protected SurveyAnswer() {
    }

    public SurveyAnswer(Member member) {
        this.member = member;
    }

    public void update(ActivityStyle activity, PlanningStyle planning, boolean hasCar, boolean separateDeparture,
                       String departure, boolean mobilityLimited, Set<Chore> avoid, Set<Chore> want,
                       StayType stayType, Map<Amenity, Integer> preferences, String wish) {
        this.activity = activity;
        this.planning = planning;
        this.hasCar = hasCar;
        this.separateDeparture = separateDeparture;
        this.departure = departure;
        this.mobilityLimited = mobilityLimited;
        this.avoid.clear();
        this.avoid.addAll(avoid);
        this.want.clear();
        this.want.addAll(want);
        this.stayType = stayType;
        this.preferences.clear();
        this.preferences.putAll(preferences);
        this.wish = wish;
        // 답이 바뀌었을 수 있으니 지어 둔 유형은 버리고 다음에 새로 짓는다
        keepType(null, null, List.of());
        member.finishSurvey();
    }

    public void keepType(String name, String line, List<String> tags) {
        this.typeName = name;
        this.typeLine = line;
        this.typeTags = tags.isEmpty() ? null : String.join("\n", tags);
    }

    public Member getMember() { return member; }
    public ActivityStyle getActivity() { return activity; }
    public PlanningStyle getPlanning() { return planning; }
    public boolean isHasCar() { return hasCar; }
    public boolean isSeparateDeparture() { return separateDeparture; }
    public String getDeparture() { return departure; }
    public boolean isMobilityLimited() { return mobilityLimited; }
    public Set<Chore> getAvoid() { return avoid; }
    public Set<Chore> getWant() { return want; }
    public StayType getStayType() { return stayType; }
    public Map<Amenity, Integer> getPreferences() { return preferences; }
    public String getWish() { return wish; }
    public String getTypeName() { return typeName; }
    public String getTypeLine() { return typeLine; }
    public List<String> getTypeTags() { return typeTags == null ? List.of() : List.of(typeTags.split("\n")); }
}
