package com.tripmate.dto;

import com.tripmate.entity.PackingItem;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class PackingDto {

    private PackingDto() {
    }

    // GET /api/trips/1/packing  -> [ { "id": 3, "label": "휴대폰 충전기", "packed": false } ]   늘 내 것만
    public record Item(Long id, String label, boolean packed) {

        public static Item from(PackingItem item) {
            return new Item(item.getId(), item.getLabel(), item.isPacked());
        }
    }

    // POST /api/trips/1/packing  { "label": "안대" }
    public record AddRequest(@NotBlank @Size(max = 20) String label) {
    }

    // PUT /api/trips/1/packing/3  { "packed": true }
    public record PackRequest(boolean packed) {
    }
}
