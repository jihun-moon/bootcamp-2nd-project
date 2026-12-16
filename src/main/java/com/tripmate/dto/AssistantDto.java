package com.tripmate.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AssistantDto {

    public static final int MAX_QUESTION = 300;

    private AssistantDto() {
    }

    // GET /api/trips/1/assistant   { "enabled": true, "left": 18, "perHour": 20 }
    // enabled 가 false 면 화면은 질문 칸 대신 안내만 보인다. left 는 이번 한 시간에 더 물을 수 있는 수
    public record Status(boolean enabled, int left, int perHour) {
    }

    // POST /api/trips/1/assistant
    // { "question": "나 뭐 챙겨야 해?", "history": [{ "question": "...", "answer": "..." }] }
    // history 는 화면이 들고 있던 앞의 문답(3개까지). 서버는 대화를 저장하지 않는다
    public record Question(@NotBlank @Size(max = MAX_QUESTION) String question,
            @Size(max = 3) List<@Valid Turn> history) {
    }

    public record Turn(@NotBlank @Size(max = MAX_QUESTION) String question, @NotBlank @Size(max = 2000) String answer) {
    }

    // { "answer": "민지 님은 장보기 담당이라 ...", "message": null }   키가 없으면 answer 가 null 이고 message 에 안내
    public record Reply(String answer, String message) {
    }
}
