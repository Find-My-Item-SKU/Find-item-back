package com.capstone.findmyitem.storage.service;

import com.capstone.findmyitem.storage.dto.CurrentStorageInfo;

/**
 * C10 계약 (T1 제공 -> T5 사용, 내부 전용)
 */
public interface StorageReadService {
    CurrentStorageInfo getCurrentStorage(Long foundItemId);
}
