package com.capstone.findmyitem.common.security;

import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RevokedSessions {
    private final JdbcTemplate db;

    public RevokedSessions(JdbcTemplate db) { this.db = db; }

    public boolean contains(String tokenId) {
        return tokenId == null || db.queryForObject("SELECT COUNT(*) FROM revoked_sessions WHERE token_id=?",
                Integer.class, tokenId) > 0;
    }

    @Transactional
    public void revoke(AuthenticatedUser actor) {
        // Keep a grace period beyond decoder clock skew. No background task is required.
        db.update("DELETE FROM revoked_sessions WHERE expires_at<?", Instant.now().minusSeconds(120).getEpochSecond());
        db.update("INSERT IGNORE INTO revoked_sessions(token_id,expires_at) VALUES(?,?)",
                actor.tokenId(), actor.expiresAt());
    }
}
