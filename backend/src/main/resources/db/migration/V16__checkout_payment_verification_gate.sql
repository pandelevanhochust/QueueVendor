-- Ticket 05: Staff payment verification gate on booking_checkout (strict 10m OPEN expiry + 30m AWAITING_VERIFICATION)

ALTER TABLE booking_checkout DROP CONSTRAINT IF EXISTS chk_checkout_status;
ALTER TABLE booking_checkout ALTER COLUMN status TYPE VARCHAR(24);
ALTER TABLE booking_checkout
    ADD CONSTRAINT chk_checkout_status
    CHECK (status IN ('OPEN', 'AWAITING_VERIFICATION', 'COMPLETED', 'CANCELED'));

ALTER TABLE booking_checkout ADD COLUMN transfer_submitted_at TIMESTAMPTZ;
ALTER TABLE booking_checkout ADD COLUMN verified_by_id BIGINT REFERENCES account(id) ON DELETE SET NULL;
ALTER TABLE booking_checkout ADD COLUMN verified_at TIMESTAMPTZ;
ALTER TABLE booking_checkout ADD COLUMN rejected_reason VARCHAR(300);

CREATE INDEX idx_checkout_pending_verification
    ON booking_checkout (studio_id, operating_day_id, transfer_submitted_at)
    WHERE status = 'AWAITING_VERIFICATION';
