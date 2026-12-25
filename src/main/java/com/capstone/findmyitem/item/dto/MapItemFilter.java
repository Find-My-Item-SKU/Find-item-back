package com.capstone.findmyitem.item.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MapItemFilter(
        String itemType,
        Long categoryId,
        BigDecimal latitude,
        BigDecimal longitude,
        Integer radiusMeters,
        LocalDateTime fromOccurredAt,
        LocalDateTime toOccurredAt,
        String sort
) {
}
