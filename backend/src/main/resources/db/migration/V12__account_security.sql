-- Sprint 8: contact verification, password reset, session limits, immediate access-token revocation.

-- One-time codes for e-mail/phone verification and password reset. Only an HMAC of the code is stored, bound to the
-- row id. A new code supersedes the previous active one for the same user and purpose.
CREATE TABLE verification_codes (
    id            UUID PRIMARY KEY,
    user_id       UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose       VARCHAR(30)  NOT NULL,
    channel       VARCHAR(10)  NOT NULL,
    destination   VARCHAR(254) NOT NULL,
    code_hash     VARCHAR(64)  NOT NULL,
    expires_at    TIMESTAMPTZ  NOT NULL,
    attempts      INT          NOT NULL DEFAULT 0,
    max_attempts  INT          NOT NULL,
    consumed_at   TIMESTAMPTZ,
    superseded_at TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_verification_codes_purpose CHECK (purpose IN ('VERIFY_EMAIL', 'VERIFY_PHONE', 'RESET_PASSWORD')),
    CONSTRAINT chk_verification_codes_channel CHECK (channel IN ('EMAIL', 'SMS')),
    CONSTRAINT chk_verification_codes_attempts CHECK (attempts >= 0 AND max_attempts > 0)
);
CREATE INDEX idx_verification_codes_user_purpose ON verification_codes (user_id, purpose, created_at DESC);
CREATE INDEX idx_verification_codes_expires ON verification_codes (expires_at);

ALTER TABLE auth_sessions DROP CONSTRAINT chk_auth_sessions_revoke_reason;
ALTER TABLE auth_sessions ADD CONSTRAINT chk_auth_sessions_revoke_reason CHECK (revoke_reason IS NULL OR revoke_reason IN
    ('ROTATED', 'LOGOUT', 'REUSE_DETECTED', 'PASSWORD_CHANGED', 'ACCOUNT_DISABLED', 'SESSION_LIMIT', 'USER_REVOKED', 'PASSWORD_RESET'));
-- Access-token checks look up live sessions of a family on every request.
CREATE INDEX idx_auth_sessions_family_live ON auth_sessions (family_id) WHERE revoked_at IS NULL;
