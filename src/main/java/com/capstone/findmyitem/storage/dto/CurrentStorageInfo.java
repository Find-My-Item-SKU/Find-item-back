package com.capstone.findmyitem.storage.dto;

public record CurrentStorageInfo(
        Long storageRecordId,
        Long locationId,
        String storageStatus,
        String privatePickupNote
) {
}
