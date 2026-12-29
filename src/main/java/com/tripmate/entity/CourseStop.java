package com.tripmate.entity;

import jakarta.persistence.*;

// 방장이 정한 여행 코스의 한 곳. 장소는 카카오맵에서 온 것만 담는다. 차례는 넣은 순서(id)다
@Entity
public class CourseStop {

    public enum Kind {
        PLAY("구경"), LUNCH("점심"), CAFE("카페"), MART("장보기");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    // 며칠째(1부터). 날짜로 두면 방 날짜를 옮길 때 코스가 어긋난다
    @Column(nullable = false)
    private int dayNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 200)
    private String address;

    @Column(nullable = false, length = 100)
    private String url;

    private double x;
    private double y;

    protected CourseStop() {
    }

    public CourseStop(Trip trip, int dayNo, Kind kind, String name, String address, String url, double x, double y) {
        this.trip = trip;
        this.dayNo = dayNo;
        this.kind = kind;
        this.name = name;
        this.address = address;
        this.url = url;
        this.x = x;
        this.y = y;
    }

    public int getDayNo() { return dayNo; }
    public Kind getKind() { return kind; }
    public String getName() { return name; }
    public String getAddress() { return address; }
    public String getUrl() { return url; }
    public double getX() { return x; }
    public double getY() { return y; }
}
