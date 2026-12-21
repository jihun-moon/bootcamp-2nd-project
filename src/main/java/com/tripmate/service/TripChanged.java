package com.tripmate.service;

// 방 안의 무언가가 바뀌었다는 알림. what 은 화면이 무엇을 다시 읽을지 고르는 데 쓴다(static/js 의 listen)
public record TripChanged(Long tripId, String what) {

    public static final String TRIP = "trip";
    public static final String MEMBERS = "members";
    public static final String DATES = "dates";
    public static final String ROLES = "roles";
    public static final String CARS = "cars";
    public static final String STAYS = "stays";
    public static final String SHOPPING = "shopping";
    public static final String SETTLE = "settle";
    public static final String NUDGES = "nudges";
    public static final String DELETED = "deleted";
}
