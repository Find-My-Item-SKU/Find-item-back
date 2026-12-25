package com.capstone.findmyitem.location.dto;

public record StorageLocationInfo(
        Long id,
        String name,
        String publicAreaLabel,
        boolean isAvailable,
        boolean isTestLocation
) {
}
