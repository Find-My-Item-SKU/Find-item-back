package com.capstone.findmyitem.item.dto;

public record FoundItemForReturnInfo(
        Long itemId,
        String status,
        Long ownerUserId
) {
}
