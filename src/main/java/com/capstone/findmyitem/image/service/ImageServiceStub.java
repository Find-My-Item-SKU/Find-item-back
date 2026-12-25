package com.capstone.findmyitem.image.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.image.dto.PrivateImageRefInfo;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ImageServiceStub implements ImageService {

    @Override
    public List<PrivateImageRefInfo> getVerificationImages(Long foundItemId) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C6 ImageService.getVerificationImages는 T3(황서현) 담당 스텁입니다.");
    }
}
