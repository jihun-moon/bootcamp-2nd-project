package com.tripmate.entity;

import jakarta.persistence.*;

import java.time.Instant;

// 콕 찌르기나 방 소식 하나. 단톡방에 글을 붙여 넣지 않아도 찔린 사람이 방 화면을 열면 맨 위에 뜬다.
// 글은 사람이 쓰지 않고 정해진 할 일(kind)만 고른다. 남의 화면에 아무 글이나 띄우는 길이 되지 않게
@Entity
public class Nudge {

    // 앞 여섯은 안 한 사람만 찌르는 할 일, DATES_SET 부터는 정해졌거나 지금 일어난 소식.
    // 주소는 /trips/1 뒤. 화면 JS 의 renderNudge·sendReminder·tellFriends 가 같은 이름을 보낸다
    public enum Kind {
        SURVEY("설문 1분", "/survey"),
        DATES("되는 날 고르기", ""),
        VOTE("숙소 한 표", "/stays"),
        SHOPPING("장보기 쓴 돈 적기", "/shopping"),
        DUES("회비 보내기", ""),
        SETTLE("정산 보내기", "/receipt"),
        DATES_SET("날짜가 정해졌어요", ""),
        STAY_SET("숙소가 정해졌어요", "/stays"),
        COURSE_SET("여행 코스가 나왔어요", ""),
        ROLES_SET("역할이 나왔어요", "/roles"),
        SHOPPING_SET("살 것·챙길 것을 봐 주세요", "/shopping"),
        SETTLE_SET("정산이 나왔어요", "/receipt"),
        ROOMS_SET("방 뽑기 결과가 나왔어요", ""),
        TRIP_SOON("내일 출발이에요", ""),
        CAR_LEFT("태우러 출발했어요", ""),
        CAR_NEAR("태우는 곳에 곧 도착해요", "");

        private final String label;
        private final String path;

        Kind(String label, String path) {
            this.label = label;
            this.path = path;
        }

        public String getLabel() { return label; }
        public String getPath() { return path; }
        public boolean isNews() { return compareTo(DATES_SET) >= 0; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    // 찔린 사람
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member target;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    // 찌른 사람 이름. 그 사람이 방을 나가도 "누가 찔렀는지"는 남게 글자로 둔다.
    // 이름은 20자까지지만 같은 이름이면 "(2)" 가 붙어 더 길어진다
    @Column(nullable = false, length = 30)
    private String fromName;

    @Column(nullable = false)
    private Instant createdAt;

    // 카톡으로도 보냈나. 같은 콕이 카톡으로 두 번 가지 않게 한다. null = 안 보냄(기존 행에 NOT NULL 칸을 더하지 않게)
    private Boolean talked;

    protected Nudge() {
    }

    public Nudge(Trip trip, Member target, Kind kind, String fromName, Instant createdAt) {
        this.trip = trip;
        this.target = target;
        this.kind = kind;
        this.fromName = fromName;
        this.createdAt = createdAt;
    }

    public void markTalked() {
        this.talked = true;
    }

    public Long getId() { return id; }
    public Member getTarget() { return target; }
    public Kind getKind() { return kind; }
    public String getFromName() { return fromName; }
    public boolean isTalked() { return Boolean.TRUE.equals(talked); }
}
