package com.tripmate.entity;

import jakarta.persistence.*;

// 각자 챙길 것 한 줄(충전기, 갈아입을 옷). 본인만 본다
@Entity
public class PackingItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member member;

    @Column(length = 20, nullable = false)
    private String label;

    private boolean packed;

    protected PackingItem() {
    }

    public PackingItem(Member member, String label) {
        this.member = member;
        this.label = label;
    }

    public void pack(boolean packed) { this.packed = packed; }

    public Long getId() { return id; }
    public String getLabel() { return label; }
    public boolean isPacked() { return packed; }
}
