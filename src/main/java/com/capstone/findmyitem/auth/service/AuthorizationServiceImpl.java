package com.capstone.findmyitem.auth.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AuthorizationServiceImpl implements AuthorizationService {

    private final UserRepository users;

    public AuthorizationServiceImpl(UserRepository users) {
        this.users = users;
    }

    @Override
    public void requireAdmin(Long actorUserId) {
        if (actorUserId == null || actorUserId <= 0) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        users.findById(actorUserId).filter(u -> u.isActive() && u.getRole() == com.capstone.findmyitem.common.domain.UserRole.ADMIN)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
    }
}
