package com.capstone.findmyitem.storage.service;

/**
 * C11 계약 (T1 제공 -> T5 사용)
 */
public interface StorageReturnService {
    void completeReturn(Long foundItemId, Long adminUserId);
}
