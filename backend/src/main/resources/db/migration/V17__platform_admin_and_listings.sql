-- Ticket 06: Platform Admin role (studio_id NULL) and Studio Listing moderation table

ALTER TABLE account ALTER COLUMN studio_id DROP NOT NULL;
ALTER TABLE account DROP CONSTRAINT IF EXISTS chk_account_role;
ALTER TABLE account
    ADD CONSTRAINT chk_account_role
    CHECK (role IN ('OWNER_ADMIN', 'CO_ADMIN', 'STAFF', 'PLATFORM_ADMIN'));
ALTER TABLE account
    ADD CONSTRAINT chk_account_studio_scope
    CHECK ((role = 'PLATFORM_ADMIN' AND studio_id IS NULL) OR (role <> 'PLATFORM_ADMIN' AND studio_id IS NOT NULL));

ALTER TABLE auth_session ALTER COLUMN studio_id DROP NOT NULL;
ALTER TABLE auth_session DROP CONSTRAINT IF EXISTS chk_auth_session_role;
ALTER TABLE auth_session
    ADD CONSTRAINT chk_auth_session_role
    CHECK (role IN ('OWNER_ADMIN', 'CO_ADMIN', 'STAFF', 'PLATFORM_ADMIN'));

CREATE TABLE listing (
    id              BIGSERIAL PRIMARY KEY,
    studio_id       BIGINT NOT NULL UNIQUE REFERENCES studio(id) ON DELETE CASCADE,
    status          VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    is_visible      BOOLEAN NOT NULL DEFAULT FALSE,
    tagline         VARCHAR(160) NOT NULL DEFAULT '',
    address         VARCHAR(240) NOT NULL DEFAULT '',
    district        VARCHAR(80) NOT NULL DEFAULT '',
    city            VARCHAR(80) NOT NULL DEFAULT '',
    description     TEXT NOT NULL DEFAULT '',
    cover_image_key VARCHAR(300),
    gallery_json    TEXT NOT NULL DEFAULT '[]',
    reviewed_by_id  BIGINT REFERENCES account(id) ON DELETE SET NULL,
    review_note     VARCHAR(500),
    submitted_at    TIMESTAMPTZ,
    reviewed_at     TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_listing_status CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'SUSPENDED'))
);

CREATE INDEX idx_listing_status_visible ON listing(status, is_visible);
