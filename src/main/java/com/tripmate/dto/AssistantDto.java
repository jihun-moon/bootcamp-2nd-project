package com.tripmate.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AssistantDto {

    public static final int MAX_QUESTION = 1000;

    private AssistantDto() {
    }

    // GET /api/trips/1/assistant   { "enabled": true, "left": 18, "perHour": 20, "doneToday": false }
    // enabled 가 false 면 화면은 질문 칸 대신 안내만 보인다. left 는 이번 한 시간에 더 물을 수 있는 수,
    // doneToday 는 하루 토큰 몫을 다 써서 내일까지 못 묻는지
    public record Status(boolean enabled, int left, int perHour, boolean doneToday) {
    }

    // POST /api/trips/1/assistant
    // { "question": "나 뭐 챙겨야 해?", "history": [{ "question": "...", "answer": "..." }] }
    // history 는 화면이 들고 있던 앞의 문답(3개까지). 서버는 대화를 저장하지 않는다
    public record Question(@NotBlank @Size(max = MAX_QUESTION) String question,
            @Size(max = 3) List<@Valid Turn> history) {
    }

    public record Turn(@NotBlank @Size(max = MAX_QUESTION) String question, @NotBlank @Size(max = 2000) String answer) {
    }

    // { "answer": "민지 님은 장보기 담당이라 ...", "message": null, "actions": [] }
    // 키가 없으면 answer 가 null 이고 message 에 안내. actions 는 누르면 저장되는 단추(보통 비어 있다)
    public record Reply(String answer, String message, List<Action> actions) {
    }

    // { "title": "쓴 돈 96,000원", "detail": "식비 · 고기 · 재현 님이 냄", "button": "적기",
    //   "method": "POST", "path": "/expenses", "body": { "kind": "FOOD", "memo": "고기", "amount": 96000 } }
    // 화면은 누르면 /api/trips/{이 방} 뒤에 path 를 붙여 부른다. method 가 GET 이면 그 화면을 열고, CLICK 이면 path 의 메뉴 단추를 누른다
    public record Action(String title, String detail, String button, String method, String path, Object body) {
    }
}
