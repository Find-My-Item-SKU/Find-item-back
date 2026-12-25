package com.capstone.findmyitem.storage.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.storage.dto.CurrentStorageInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class StorageReadServiceStub implements StorageReadService {

    @Override
    public CurrentStorageInfo getCurrentStorage(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C10 StorageReadService.getCurrentStorage는 Phase 2에서 구현됩니다.");
    }
}
