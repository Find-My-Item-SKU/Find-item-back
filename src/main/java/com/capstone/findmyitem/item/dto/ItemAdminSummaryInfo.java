package com.capstone.findmyitem.item.dto;

public record ItemAdminSummaryInfo(
        Long itemId,
        String itemType,
        String title,
        String status,
        int publicImageCount,
        int privateImageCount
) {
}
