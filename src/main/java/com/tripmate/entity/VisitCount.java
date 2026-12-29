package com.tripmate.entity;

import jakarta.persistence.*;

import java.time.LocalDate;

// 하루에 자리마다 몇 번 열렸는지 숫자 하나. 누가 열었는지는 아무 데도 남기지 않는다
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"visited_on", "place"}))
public class VisitCount {

    // 처음 온 사람이 방을 만들기까지 지나는 차례. 어디서 많이 떠나는지 본다
    public enum Place { HOME, FILM, DEMO, NEW_TRIP, TRIP }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate visitedOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Place place;

    @Column(nullable = false)
    private long total;

    protected VisitCount() {
    }

    public VisitCount(LocalDate visitedOn, Place place) {
        this.visitedOn = visitedOn;
        this.place = place;
        this.total = 1;
    }
}
