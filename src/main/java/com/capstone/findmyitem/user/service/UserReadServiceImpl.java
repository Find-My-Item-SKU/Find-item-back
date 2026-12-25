package com.capstone.findmyitem.user.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.user.dto.UserBriefInfo;
import com.capstone.findmyitem.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserReadServiceImpl implements UserReadService {

    private final UserRepository users;

    public UserReadServiceImpl(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserBriefInfo requireActiveUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(ErrorCode.USER_NOT_AVAILABLE);
        }
        return users.findById(userId).filter(u -> u.isActive())
                .map(u -> new UserBriefInfo(u.getId(), u.getNickname(), u.getRole().name()))
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_AVAILABLE));
    }
}
