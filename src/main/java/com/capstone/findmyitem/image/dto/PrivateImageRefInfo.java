package com.capstone.findmyitem.image.dto;

public record PrivateImageRefInfo(
        Long imageId,
        String privateStorageKey,
        String mimeType
) {
}
