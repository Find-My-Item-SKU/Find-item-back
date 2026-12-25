package com.capstone.findmyitem.storage.dto;

public record StoragePendingInfo(
        Long storageRecordId,
        Long itemId,
        String storageStatus
) {
}
