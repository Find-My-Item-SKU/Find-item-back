package com.capstone.findmyitem.storage.service;

import com.capstone.findmyitem.storage.dto.StoragePendingInfo;

/**
 * C3 계약 (T1 제공 -> T3 사용)
 * 순환 참조 방지를 위해 StorageAdminService와 별도 Bean으로 분리.
 */
public interface StorageRegistrationService {
    StoragePendingInfo registerPending(Long itemId, Long storageLocationId, Long requestedByUserId);
}
