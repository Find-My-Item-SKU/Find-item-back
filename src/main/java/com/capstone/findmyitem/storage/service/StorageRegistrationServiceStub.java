package com.capstone.findmyitem.storage.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.location.service.LocationService;
import com.capstone.findmyitem.storage.dto.StoragePendingInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class StorageRegistrationServiceStub implements StorageRegistrationService {

    private final LocationService locationService;

    public StorageRegistrationServiceStub(LocationService locationService) {
        this.locationService = locationService;
    }

    @Override
    public StoragePendingInfo registerPending(Long itemId, Long storageLocationId, Long requestedByUserId) {
        locationService.requireSelectable(storageLocationId);
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C3 StorageRegistrationService.registerPending은 Phase 2에서 구현됩니다.");
    }
}
