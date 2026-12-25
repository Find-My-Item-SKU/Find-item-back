package com.capstone.findmyitem.item.service;

import com.capstone.findmyitem.item.dto.FoundItemForReturnInfo;

/**
 * C7, C8, C9 계약 (T3 제공 -> T1, T5 사용)
 * 순환 참조 방지를 위해 ItemRegistrationService와 별도 Bean으로 분리.
 */
public interface ItemStatusService {
    void markStored(Long foundItemId);

    FoundItemForReturnInfo lockFoundItemForReturn(Long foundItemId);

    void markReturnInProgress(Long foundItemId);

    void markReturned(Long foundItemId);
}
