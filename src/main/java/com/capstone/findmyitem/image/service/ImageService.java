package com.capstone.findmyitem.image.service;

import com.capstone.findmyitem.image.dto.PrivateImageRefInfo;
import java.util.List;

/**
 * C6 계약 (T3 제공 -> T5 사용, 백엔드 내부 전용)
 */
public interface ImageService {
    List<PrivateImageRefInfo> getVerificationImages(Long foundItemId);
}
