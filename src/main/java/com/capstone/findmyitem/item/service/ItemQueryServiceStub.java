package com.capstone.findmyitem.item.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.item.dto.FoundItemForClaimInfo;
import com.capstone.findmyitem.item.dto.ItemAdminSummaryInfo;
import com.capstone.findmyitem.item.dto.MapItemFilter;
import com.capstone.findmyitem.item.dto.MapItemInfo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ItemQueryServiceStub implements ItemQueryService {

    @Override
    public Page<MapItemInfo> searchPublicMapItems(MapItemFilter filter, Pageable pageable) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C4 ItemQueryService.searchPublicMapItems는 T3(황서현) 담당 스텁입니다.");
    }

    @Override
    public FoundItemForClaimInfo getFoundItemForClaim(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C5 ItemQueryService.getFoundItemForClaim은 T3(황서현) 담당 스텁입니다.");
    }

    @Override
    public ItemAdminSummaryInfo getAdminItemSummary(Long itemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C14 ItemQueryService.getAdminItemSummary는 T3(황서현) 담당 스텁입니다.");
    }
}
