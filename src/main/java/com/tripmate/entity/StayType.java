package com.tripmate.entity;

// 설문 "어떤 숙소가 끌려요?"의 답. 지도는 시설("화장실 2개")로는 못 찾고 숙소 종류로는 잘 찾아서 추천은 이 답으로 한다
public enum StayType {
    PRIVATE_HOUSE("독채", "독채펜션"),
    POOL_VILLA("풀빌라", "풀빌라"),
    GLAMPING("글램핑", "글램핑"),
    HOTEL("호텔·리조트", "리조트"),
    ANY("아무 데나", "펜션");

    private final String label;
    private final String searchWord;

    StayType(String label, String searchWord) {
        this.label = label;
        this.searchWord = searchWord;
    }

    public String getLabel() { return label; }
    public String getSearchWord() { return searchWord; }
}
