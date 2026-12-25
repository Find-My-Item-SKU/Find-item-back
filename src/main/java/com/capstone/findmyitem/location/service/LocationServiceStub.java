package com.capstone.findmyitem.location.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.location.dto.PickupLocationInfo;
import com.capstone.findmyitem.location.dto.StorageLocationInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class LocationServiceStub implements LocationService {

    @Override
    public StorageLocationInfo requireSelectable(Long storageLocationId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C2 LocationService.requireSelectable은 T4(방준식) 담당 스텁입니다.");
    }

    @Override
    public PickupLocationInfo getPickupLocationForApprovedRequest(Long locationId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C17 LocationService.getPickupLocationForApprovedRequest는 T4(방준식) 담당 스텁입니다.");
    }
}
