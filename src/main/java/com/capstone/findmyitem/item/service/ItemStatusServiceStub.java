package com.capstone.findmyitem.item.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.item.dto.FoundItemForReturnInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ItemStatusServiceStub implements ItemStatusService {

    @Override
    public void markStored(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C7 ItemStatusService.markStored는 T3(황서현) 담당 스텁입니다.");
    }

    @Override
    public FoundItemForReturnInfo lockFoundItemForReturn(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C8 ItemStatusService.lockFoundItemForReturn은 T3(황서현) 담당 스텁입니다.");
    }

    @Override
    public void markReturnInProgress(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C9 ItemStatusService.markReturnInProgress는 T3(황서현) 담당 스텁입니다.");
    }

    @Override
    public void markReturned(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C9 ItemStatusService.markReturned는 T3(황서현) 담당 스텁입니다.");
    }
}
