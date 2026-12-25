package com.capstone.findmyitem.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.time.ZoneId;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiMeta(
        OffsetDateTime timestamp,
        Integer page,
        Integer size,
        Long totalElements
) {
    private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

    public static ApiMeta now() {
        return new ApiMeta(OffsetDateTime.now(SEOUL_ZONE), null, null, null);
    }

    public static ApiMeta ofPage(int page, int size, long totalElements) {
        return new ApiMeta(OffsetDateTime.now(SEOUL_ZONE), page, size, totalElements);
    }
}
