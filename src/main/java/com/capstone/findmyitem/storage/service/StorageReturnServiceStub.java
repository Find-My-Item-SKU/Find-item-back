package com.capstone.findmyitem.storage.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class StorageReturnServiceStub implements StorageReturnService {

    @Override
    public void completeReturn(Long foundItemId, Long adminUserId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C11 StorageReturnService.completeReturn은 Phase 2에서 구현됩니다.");
    }
}
