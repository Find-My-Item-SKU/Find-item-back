package com.capstone.findmyitem.notification.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class NotificationServiceStub implements NotificationService {

    @Override
    public void createReturnStatusNotice(
            Long recipientUserId,
            Long returnRequestId,
            String notificationType,
            String title,
            String message
    ) {
        throw new BusinessException(ErrorCode.FEATURE_NOT_IMPLEMENTED, "C12 NotificationService.createReturnStatusNotice는 Phase 2에서 구현됩니다.");
    }
}
