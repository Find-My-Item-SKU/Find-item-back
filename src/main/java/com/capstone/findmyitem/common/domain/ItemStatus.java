package com.capstone.findmyitem.common.domain;

public enum ItemStatus {
    // LOST 상태
    SEARCHING,
    RESOLVED,

    // FOUND 상태
    REGISTERED,
    STORAGE_PENDING,
    STORED,
    RETURNED,
    TRANSFERRED,

    // 공통 진행 상태
    RETURN_IN_PROGRESS
}
