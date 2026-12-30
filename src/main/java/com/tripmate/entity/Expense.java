package com.tripmate.entity;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// 여행에서 한 사람이 먼저 낸 돈 한 건(숙소 잔금, 기름값·톨비, 식비…). 장보기에서 "내가 살게"로 적은 돈은 장보기 표에 있어 여기 다시 적지 않는다
@Entity
public class Expense {

    public static final int MAX_DETAIL = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member payer;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExpenseKind kind;

    private String memo;
    private int amount;

    // 무엇을 샀는지("삼겹살 32,000 · 상추 3,000"). 총무가 나중에 떠올리라고 영수증 사진에서 읽어 둔다
    @Column(length = MAX_DETAIL)
    private String detail;

    // 쓴 날(여행 중 며칠째). 비면 날짜 모름이라 늦게 온 사람도 같이 나눈다
    private LocalDate spentOn;

    // 이 돈을 나눌 사람(참여자 id). 비어 있으면 기본(모두, 규칙이 켜지면 기름값은 운전자 빼고·술은 마신 사람끼리).
    // 커플 동반, 일부만 간 저녁, 개인 간식처럼 "이건 이 사람들만"일 때만 고른다
    @ElementCollection
    @CollectionTable(name = "expense_sharer")
    @Column(name = "member_id")
    private Set<Long> sharerIds = new HashSet<>();

    protected Expense() {
    }

    public Expense(Trip trip, Member payer, ExpenseKind kind, String memo, int amount, Set<Long> sharerIds) {
        this.trip = trip;
        this.payer = payer;
        this.kind = kind;
        this.memo = memo;
        this.amount = amount;
        if (sharerIds != null) this.sharerIds.addAll(sharerIds);
    }

    public void changeSpentOn(LocalDate spentOn) {
        this.spentOn = spentOn;
    }

    public void writeDetail(String detail) {
        this.detail = detail;
    }

    // 나눌 사람을 지금 나눈 사람들로 굳힌다. 직접 고른 줄은 그대로 두되, 고른 사람이 다 빠져 기본대로 나누던 줄은 굳힌다
    public void keepSharers(List<Long> memberIds) {
        if (memberIds.stream().noneMatch(sharerIds::contains)) sharerIds.addAll(memberIds);
    }

    // 같은 사람의 남는 자리로 옮긴다(합치기)
    public void moveMember(Member from, Member to) {
        if (payer.getId().equals(from.getId())) payer = to;
        if (sharerIds.remove(from.getId())) sharerIds.add(to.getId());
    }

    public String getDetail() { return detail; }
    public LocalDate getSpentOn() { return spentOn; }
    public Long getId() { return id; }
    public Member getPayer() { return payer; }
    public ExpenseKind getKind() { return kind; }
    public String getMemo() { return memo; }
    public int getAmount() { return amount; }
    public Set<Long> getSharerIds() { return sharerIds; }
}
