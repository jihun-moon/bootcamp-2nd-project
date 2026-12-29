package com.tripmate.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.util.EnumSet;
import java.util.Set;

@Entity
@DynamicUpdate // 바뀐 칸만 저장한다. 통째로 저장하면 같은 순간 친구가 고친 다른 칸을 옛 값으로 덮는다
public class Stay {

    // 예약 사이트 링크는 추적 값이 붙어 255자를 쉽게 넘는다. 칼럼 길이와 요청 검사(StayDto)가 이 값 하나를 같이 쓴다
    public static final int MAX_URL = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Trip trip;

    @ManyToOne(fetch = FetchType.LAZY)
    private Member addedBy;

    private String title;

    @Column(length = MAX_URL)
    private String url;

    @Column(length = MAX_URL)
    private String imageUrl;

    // 1박 가격(원). 링크의 구조화 데이터에서 읽어 채우고 올린 사람이 고칠 수 있다. 모르면 null
    private Integer price;

    // 1박 가격에 들어 있는 사람 수와, 넘는 한 사람마다 1박에 더 내는 값(원). 모르면 null
    private Integer basePeople;
    private Integer extraPrice;

    private boolean chosen;

    // 체크인 시간, 문 비밀번호, 와이파이. 방 사람만 보고 AI 에게는 넘기지 않는다
    @Column(length = 200)
    private String memo;

    // 링크 글에서 찾아 미리 채우고 올린 사람이 고친다. 정해진 목록(enum) 안에서만 고른다
    @ElementCollection
    @CollectionTable(name = "stay_amenity")
    @Enumerated(EnumType.STRING)
    @Column(name = "amenity")
    private Set<Amenity> amenities = EnumSet.noneOf(Amenity.class);

    protected Stay() {
    }

    public Stay(Trip trip, Member addedBy, String title, String url, String imageUrl, Integer price,
                Set<Amenity> amenities) {
        this.trip = trip;
        this.addedBy = addedBy;
        this.title = title;
        this.url = url;
        this.imageUrl = imageUrl;
        this.price = price;
        this.amenities.addAll(amenities);
    }

    public boolean isAddedBy(Member member) {
        return addedBy != null && addedBy.getId().equals(member.getId());
    }

    public void updateAmenities(Set<Amenity> next) {
        amenities.clear();
        if (next != null) {
            amenities.addAll(next);
        }
    }

    public void updateFee(Integer price, Integer basePeople, Integer extraPrice) {
        this.price = price;
        this.basePeople = basePeople;
        this.extraPrice = extraPrice;
    }

    public void choose(boolean chosen) {
        this.chosen = chosen;
    }

    public void writeMemo(String memo) {
        this.memo = (memo == null || memo.isBlank()) ? null : memo.strip();
    }

    public void forgetAddedBy() {
        addedBy = null;
    }

    public Long getId() { return id; }
    public Trip getTrip() { return trip; }
    public Member getAddedBy() { return addedBy; }
    public String getTitle() { return title; }
    public String getUrl() { return url; }
    public String getImageUrl() { return imageUrl; }
    public Integer getPrice() { return price; }
    public Integer getBasePeople() { return basePeople; }
    public Integer getExtraPrice() { return extraPrice; }
    public boolean isChosen() { return chosen; }
    public String getMemo() { return memo; }
    public Set<Amenity> getAmenities() { return amenities; }
}
