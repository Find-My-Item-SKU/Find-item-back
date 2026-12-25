package com.capstone.findmyitem.location.dto;

import java.math.BigDecimal;

public record PickupLocationInfo(
        Long locationId,
        String name,
        String address,
        String openingHours,
        BigDecimal latitude,
        BigDecimal longitude
) {
}
