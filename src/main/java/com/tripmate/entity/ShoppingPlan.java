package com.tripmate.entity;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

// 방마다 장보기 기준과 다 같이 보는 메모 하나. 없으면 술 마시는 사람은 각자 고른 "술 마셔요"로 세고, 1인 고기는 300g
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "trip_id"))
public class ShoppingPlan {

    public static final int DEFAULT_MEAT_GRAMS = 300;
    public static final int DEFAULT_MEALS = 1;
    public static final int MAX_MEMO = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    private Integer drinkers;   // null = 각자 고른 "술 마셔요"로 센다
    private int meatGrams = DEFAULT_MEAT_GRAMS;

    // 고기 굽는 횟수와 아침 해 먹는 횟수. null = 한 번. 며칠을 가도 끼니마다 해 먹지는 않는다
    private Integer bbqMeals;
    private Integer breakfasts;

    // null = 보통
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private DrinkLevel drinkLevel;

    // 살 것을 줄마다 나눠 맡지 않고 여기에 말로 적는다. 장은 같이 보고 과자는 그 자리에서 집게 되어서다
    @Column(length = MAX_MEMO)
    private String memo;

    // 이 방이 뺀 기본 목록. 다시 넣을 수 있게 무엇을 뺐는지 남긴다
    @ElementCollection
    @CollectionTable(name = "shopping_removed", joinColumns = @JoinColumn(name = "shopping_plan_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "item", nullable = false)
    private Set<ShoppingItem> removedItems = new HashSet<>();

    // 카트에 담았거나 가방에 넣은 기본 줄. 직접 더한 줄은 그 줄에 적는다(ShoppingExtra)
    @ElementCollection
    @CollectionTable(name = "shopping_checked", joinColumns = @JoinColumn(name = "shopping_plan_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "item", nullable = false)
    private Set<ShoppingItem> checkedItems = new HashSet<>();

    protected ShoppingPlan() {
    }

    public ShoppingPlan(Trip trip) {
        this.trip = trip;
    }

    // 말하지 않은 칸(null)은 그대로 둔다
    public void change(Integer drinkers, Integer meatGrams, DrinkLevel drinkLevel) {
        if (drinkers != null) this.drinkers = drinkers;
        if (meatGrams != null) this.meatGrams = meatGrams;
        if (drinkLevel != null) this.drinkLevel = drinkLevel;
    }

    public void changeMeals(Integer bbqMeals, Integer breakfasts) {
        if (bbqMeals != null) this.bbqMeals = bbqMeals;
        if (breakfasts != null) this.breakfasts = breakfasts;
    }

    public void writeMemo(String memo) { this.memo = memo; }
    public void remove(ShoppingItem item) { removedItems.add(item); }
    public void restore(ShoppingItem item) { removedItems.remove(item); }
    public void check(ShoppingItem item) { checkedItems.add(item); }
    public void uncheck(ShoppingItem item) { checkedItems.remove(item); }

    public Integer getDrinkers() { return drinkers; }
    public int getMeatGrams() { return meatGrams; }
    public Integer getBbqMeals() { return bbqMeals; }
    public Integer getBreakfasts() { return breakfasts; }
    public DrinkLevel getDrinkLevel() { return drinkLevel == null ? DrinkLevel.NORMAL : drinkLevel; }
    public String getMemo() { return memo == null ? "" : memo; }
    public Set<ShoppingItem> getRemovedItems() { return removedItems; }
    public Set<ShoppingItem> getCheckedItems() { return checkedItems; }
}
