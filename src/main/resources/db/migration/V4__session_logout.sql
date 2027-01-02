-- Store only the single-sign-in identifier, never the bearer token.
CREATE TABLE IF NOT EXISTS revoked_sessions (
    token_id VARCHAR(36) NOT NULL,
    expires_at BIGINT NOT NULL,
    PRIMARY KEY (token_id),
    KEY idx_session_expiry (expires_at)
);
