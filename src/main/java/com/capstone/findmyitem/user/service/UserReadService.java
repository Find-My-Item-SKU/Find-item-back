package com.capstone.findmyitem.user.service;

import com.capstone.findmyitem.user.dto.UserBriefInfo;

/**
 * C1 계약 (T1 제공 -> T3, T5 사용)
 */
public interface UserReadService {
    UserBriefInfo requireActiveUser(Long userId);
}
