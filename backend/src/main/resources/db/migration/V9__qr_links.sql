-- Persistent, 1-to-1 reusable QR Link per Booking (ADR-0001 & ADR-0002), strictly scoped per Studio.
-- Automatically expires 3 hours after the Booking's final Session end.

CREATE TABLE qr_link (
    token              VARCHAR(64) PRIMARY KEY,
    booking_id         BIGINT NOT NULL UNIQUE REFERENCES booking(id) ON DELETE CASCADE,
    studio_id          BIGINT NOT NULL REFERENCES studio(id) ON DELETE CASCADE,
    expires_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    profile_name       VARCHAR(120),
    first_visit        BOOLEAN,
    source             VARCHAR(100),
    social             VARCHAR(100),
    rating             VARCHAR(16),
    feedback           VARCHAR(1000),
    feedback_submitted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_qr_link_rating CHECK (rating IS NULL OR rating IN ('sad', 'neutral', 'happy'))
);
CREATE INDEX idx_qr_link_studio ON qr_link (studio_id, created_at);
CREATE INDEX idx_qr_link_expires ON qr_link (expires_at);
