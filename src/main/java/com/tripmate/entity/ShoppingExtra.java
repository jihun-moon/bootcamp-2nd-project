package com.tripmate.entity;

import jakarta.persistence.*;

// 방 사람이 직접 더한 장보기 줄("마시멜로", "튜브"). 정해진 목록(ShoppingItem)에 없는 것을 받는다.
// 줄이 방마다 하나뿐이라 "내가 살게"(buyer·amount)도 따로 표를 두지 않고 이 줄에 같이 둔다
@Entity
public class ShoppingExtra {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    @Column(length = 20, nullable = false)
    private String label;

    @Column(length = 10)
    private String quantity;

    // 사는 게 아니라 챙겨 가는 줄(쓴 돈 칸이 없다)
    private boolean bring;

    // 더한 사람. 본인과 방장이 줄을 뺄 수 있다
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member addedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    private Member buyer;

    private Integer amount;

    // 담았어요·챙겼어요. 예전 줄은 null 이라 안 챙긴 것으로 본다
    private Boolean checked;

    // 둘이 같은 줄을 거의 동시에 "내가 살게" 하면 늦은 쪽이 OptimisticLockException 으로 막혀 409
    @Version
    private Long version;

    protected ShoppingExtra() {
    }

    public ShoppingExtra(Trip trip, String label, String quantity, boolean bring, Member addedBy) {
        this.trip = trip;
        this.label = label;
        this.quantity = quantity;
        this.bring = bring;
        this.addedBy = addedBy;
    }

    public void claim(Member buyer, Integer amount) {
        this.buyer = buyer;
        this.amount = bring ? null : amount;
    }

    public void release() {
        this.buyer = null;
        this.amount = null;
        this.checked = null;
    }

    public void check(boolean checked) { this.checked = checked; }

    public Long getId() { return id; }
    public String getLabel() { return label; }
    public String getQuantity() { return quantity; }
    public boolean isBring() { return bring; }
    public Member getAddedBy() { return addedBy; }
    public Member getBuyer() { return buyer; }
    public Integer getAmount() { return amount; }
    public boolean isChecked() { return Boolean.TRUE.equals(checked); }
}
