package com.capstone.findmyitem.common.domain;

public enum ReturnRequestStatus {
    SUBMITTED,
    AI_PROCESSING,
    ADMIN_REVIEW,
    ADDITIONAL_INFO,
    APPROVED,
    REJECTED,
    COMPLETED,
    SUPERSEDED;

    public boolean canBeReplacedOnReapply() {
        return this == SUBMITTED || this == AI_PROCESSING
                || this == ADMIN_REVIEW || this == ADDITIONAL_INFO;
    }

    /** A rejected decision stays intact when a successor is submitted. */
    public boolean canStartReapplication() {
        return this == REJECTED || canBeReplacedOnReapply();
    }
}
