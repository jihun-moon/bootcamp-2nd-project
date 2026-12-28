package com.tripmate.entity;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

// 방마다 장보기 기준 하나. 없으면 술 마시는 사람은 각자 고른 "술 마셔요"로 세고, 1인 고기는 300g
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "trip_id"))
public class ShoppingPlan {

    public static final int DEFAULT_MEAT_GRAMS = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    private Integer drinkers;   // null = 각자 고른 "술 마셔요"로 센다
    private int meatGrams = DEFAULT_MEAT_GRAMS;

    // 이 방이 뺀 기본 목록. 다시 넣을 수 있게 무엇을 뺐는지 남긴다
    @ElementCollection
    @CollectionTable(name = "shopping_removed", joinColumns = @JoinColumn(name = "shopping_plan_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "item", nullable = false)
    private Set<ShoppingItem> removedItems = new HashSet<>();

    protected ShoppingPlan() {
    }

    public ShoppingPlan(Trip trip) {
        this.trip = trip;
    }

    // 말하지 않은 칸(null)은 그대로 둔다
    public void change(Integer drinkers, Integer meatGrams) {
        if (drinkers != null) this.drinkers = drinkers;
        if (meatGrams != null) this.meatGrams = meatGrams;
    }

    public void remove(ShoppingItem item) { removedItems.add(item); }
    public void restore(ShoppingItem item) { removedItems.remove(item); }

    public Integer getDrinkers() { return drinkers; }
    public int getMeatGrams() { return meatGrams; }
    public Set<ShoppingItem> getRemovedItems() { return removedItems; }
}
