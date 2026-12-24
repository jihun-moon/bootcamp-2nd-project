package com.tripmate.dto;

import com.tripmate.entity.Nudge;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class NudgeDto {

    private NudgeDto() {
    }

    // { "memberIds": [3, 4], "kind": "DATES_SET", "talkText": "[겨울 펜션] 날짜 정했어요: 1월 15일" }
    // talkText 는 카톡에만 쓰는 글(안 보내면 정해진 한 줄). 앱 화면에는 누가 보내든 정해진 글만 뜬다.
    // appOnlyIds 는 카톡은 빼고 앱에만 띄울 사람. 할 일이 셋 남은 친구에게 카톡 세 개가 가지 않게 한다
    public record SendRequest(@NotEmpty @Size(max = 50) List<@NotNull Long> memberIds, @NotNull Nudge.Kind kind,
                              @Size(max = 2000) String talkText, @Size(max = 50) List<Long> appOnlyIds) {

        public SendRequest(List<Long> memberIds, Nudge.Kind kind) {
            this(memberIds, kind, null, null);
        }
    }

    // { "sent": 2, "skipped": 1, "talk": { "connected": true, "sent": 2 } }
    // skipped 는 한 시간 안에 같은 일로 이미 찔린 사람. talk 는 카톡 보내기를 꺼 둔 서버면 null
    public record SendResult(int sent, int skipped, TalkResult talk) {
    }

    // connected 가 false 면 보내는 사람이 아직 카카오 메시지 동의를 안 했다
    public record TalkResult(boolean connected, int sent) {
    }

    // { "id": 7, "fromName": "민지", "kind": "VOTE", "news": false, "label": "숙소 한 표", "path": "/stays", "at": "..." }
    // news 가 true 면 할 일이 아니라 소식("날짜가 정해졌어요")
    public record View(Long id, String fromName, Nudge.Kind kind, boolean news, String label, String path,
                       Instant at) {

        public static View of(Nudge nudge) {
            var kind = nudge.getKind();
            return new View(nudge.getId(), nudge.getFromName(), kind, kind.isNews(), kind.getLabel(),
                    kind.getPath(), nudge.getCreatedAt());
        }
    }
}
