package com.capstone.findmyitem.item.dto;

public record FoundItemForClaimInfo(
        Long itemId,
        Long ownerUserId,
        String status,
        boolean deleted,
        String publicTitle
) {
}
