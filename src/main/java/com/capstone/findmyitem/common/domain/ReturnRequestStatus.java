package com.capstone.findmyitem.common.domain;

public enum ReturnRequestStatus {
    SUBMITTED,
    AI_PROCESSING,
    ADMIN_REVIEW,
    ADDITIONAL_INFO,
    APPROVED,
    REJECTED,
    COMPLETED;

    public boolean canBeReplacedOnReapply() {
        return this != APPROVED && this != COMPLETED;
    }
}
