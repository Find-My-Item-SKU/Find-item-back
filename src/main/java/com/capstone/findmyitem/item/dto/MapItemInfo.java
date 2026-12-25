package com.capstone.findmyitem.item.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MapItemInfo(
        Long itemId,
        String itemType,
        String title,
        Long categoryId,
        BigDecimal latitude,
        BigDecimal longitude,
        LocalDateTime occurredAt,
        String status,
        String publicThumbnailUrl
) {
}
