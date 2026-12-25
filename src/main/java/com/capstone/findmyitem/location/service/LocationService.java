package com.capstone.findmyitem.location.service;

import com.capstone.findmyitem.location.dto.PickupLocationInfo;
import com.capstone.findmyitem.location.dto.StorageLocationInfo;

/**
 * C2, C17 계약 (T4 제공 -> T1, T3, T5 사용)
 */
public interface LocationService {
    StorageLocationInfo requireSelectable(Long storageLocationId);

    PickupLocationInfo getPickupLocationForApprovedRequest(Long locationId);
}
