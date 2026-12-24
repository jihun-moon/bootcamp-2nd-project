package com.tripmate.entity;

import jakarta.persistence.*;

import java.time.Instant;

// 콕 찌르기 하나. 단톡방에 글을 붙여 넣지 않아도 찔린 사람이 방 화면을 열면 맨 위에 뜬다.
// 글은 사람이 쓰지 않고 정해진 할 일(kind)만 고른다. 남의 화면에 아무 글이나 띄우는 길이 되지 않게
@Entity
public class Nudge {

    // 할 일과 그 화면 주소(/trips/1 뒤). 화면 JS 의 renderNudge·sendReminder 가 같은 이름을 보낸다
    public enum Kind {
        SURVEY("설문 1분", "/survey"),
        DATES("되는 날 고르기", ""),
        VOTE("숙소 한 표", "/stays"),
        SHOPPING("장보기 쓴 돈 적기", "/shopping"),
        DUES("회비 보내기", ""),
        SETTLE("정산 보내기", "/receipt");

        private final String label;
        private final String path;

        Kind(String label, String path) {
            this.label = label;
            this.path = path;
        }

        public String getLabel() { return label; }
        public String getPath() { return path; }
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

    protected Nudge() {
    }

    public Nudge(Trip trip, Member target, Kind kind, String fromName, Instant createdAt) {
        this.trip = trip;
        this.target = target;
        this.kind = kind;
        this.fromName = fromName;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Member getTarget() { return target; }
    public Kind getKind() { return kind; }
    public String getFromName() { return fromName; }
    public Instant getCreatedAt() { return createdAt; }
}
