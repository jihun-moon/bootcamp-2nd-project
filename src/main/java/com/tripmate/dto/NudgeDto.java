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

    // { "memberIds": [3, 4], "kind": "VOTE" }
    public record SendRequest(@NotEmpty @Size(max = 50) List<@NotNull Long> memberIds, @NotNull Nudge.Kind kind) {
    }

    // { "sent": 2, "skipped": 1 }   skipped 는 한 시간 안에 같은 일로 이미 찔린 사람
    public record SendResult(int sent, int skipped) {
    }

    // { "id": 7, "fromName": "민지", "kind": "VOTE", "label": "숙소 한 표", "path": "/stays", "at": "2026-12-21T09:00:00Z" }
    public record View(Long id, String fromName, Nudge.Kind kind, String label, String path, Instant at) {

        public static View of(Nudge nudge) {
            var kind = nudge.getKind();
            return new View(nudge.getId(), nudge.getFromName(), kind, kind.getLabel(), kind.getPath(),
                    nudge.getCreatedAt());
        }
    }
}
