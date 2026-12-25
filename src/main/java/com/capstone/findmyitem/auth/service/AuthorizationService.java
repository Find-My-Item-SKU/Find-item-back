package com.capstone.findmyitem.auth.service;

/**
 * C13 계약 (T1 제공 -> T4, T5 사용)
 */
public interface AuthorizationService {
    void requireAdmin(Long actorUserId);
}
