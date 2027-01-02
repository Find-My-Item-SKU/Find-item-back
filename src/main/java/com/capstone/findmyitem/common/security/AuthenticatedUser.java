package com.capstone.findmyitem.common.security;

public record AuthenticatedUser(
        Long userId,
        String email,
        String role,
        String tokenId,
        long expiresAt
) {
    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }
}
