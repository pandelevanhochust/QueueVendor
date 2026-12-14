-- Login sessions for managers and staff. Only a SHA-256 hash of the cookie token is stored.
CREATE TABLE auth_session (
    token_hash VARCHAR(64) PRIMARY KEY,
    role       VARCHAR(16) NOT NULL,          -- MANAGER or STAFF
    staff_id   BIGINT,                        -- null for MANAGER
    staff_name VARCHAR(100),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_auth_session_expires ON auth_session (expires_at);
CREATE INDEX idx_auth_session_staff ON auth_session (staff_id);
