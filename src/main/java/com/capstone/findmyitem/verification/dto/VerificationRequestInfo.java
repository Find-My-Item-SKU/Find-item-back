package com.capstone.findmyitem.verification.dto;

import java.util.List;

public record VerificationRequestInfo(
        Long returnRequestId,
        Long foundItemId,
        String itemTitle,
        String ownershipDescription,
        List<String> privateStorageKeys
) {
}
