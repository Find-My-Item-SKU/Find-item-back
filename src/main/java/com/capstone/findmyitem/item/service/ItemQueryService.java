package com.capstone.findmyitem.item.service;

import com.capstone.findmyitem.item.dto.FoundItemForClaimInfo;
import com.capstone.findmyitem.item.dto.ItemAdminSummaryInfo;
import com.capstone.findmyitem.item.dto.MapItemFilter;
import com.capstone.findmyitem.item.dto.MapItemInfo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * C4, C5, C14 계약 (T3 제공 -> T4, T5 사용)
 */
public interface ItemQueryService {
    Page<MapItemInfo> searchPublicMapItems(MapItemFilter filter, Pageable pageable);

    FoundItemForClaimInfo getFoundItemForClaim(Long foundItemId);

    ItemAdminSummaryInfo getAdminItemSummary(Long itemId);
}
