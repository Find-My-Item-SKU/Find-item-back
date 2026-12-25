package com.capstone.findmyitem.notification.service;

/**
 * C12 계약 (T1 제공 -> T5 사용)
 */
public interface NotificationService {
    void createReturnStatusNotice(
            Long recipientUserId,
            Long returnRequestId,
            String notificationType,
            String title,
            String message
    );
}
