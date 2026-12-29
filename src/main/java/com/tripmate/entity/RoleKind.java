package com.tripmate.entity;

import java.util.List;

// 새 방에는 총무와 운전만 생긴다(Role.defaultsFor). 장은 다 같이 보고 고기는 그 자리에서 굽게 되어 나머지는 정해도 안 지켜진다.
// 아래 넷은 예전에 만든 방이 아직 쓴다. 점수 규칙도 제목 문자열이 아니라 이 값으로 고른다
public enum RoleKind {
    TREASURER("총무·일정", true, 1, Chore.MONEY, List.of("회비 걷기", "일정표 공유")),
    DRIVER("운전", true, 2, Chore.DRIVING, List.of("차량 픽업", "주유")),
    GROCERY("장보기", true, 1, Chore.SHOPPING, List.of("고기 사기", "술·음료")),
    BBQ("바베큐 세팅", false, 2, Chore.COOKING, List.of("그릴 준비", "뒷정리")),
    DJ("여행 DJ", false, 1, Chore.MUSIC, List.of("플레이리스트")),
    RECORDER("기록 담당", false, 1, Chore.PHOTO, List.of("사진·영상", "후기 정리"));

    // 기본값 넷은 같은 폴더의 Role 이 처음 만들 때만 읽는다. 그 뒤로는 방마다 Role 칸을 고친다
    final String title;
    final boolean required;
    final int capacity;
    final List<String> tasks;
    private final Chore chore;

    RoleKind(String title, boolean required, int capacity, Chore chore, List<String> tasks) {
        this.title = title;
        this.required = required;
        this.capacity = capacity;
        this.chore = chore;
        this.tasks = tasks;
    }

    public Chore getChore() { return chore; }
}
