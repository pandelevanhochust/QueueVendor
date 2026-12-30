-- Ticket 04: PostgreSQL btree_gist Fixed-Time room_reservation exclusion constraint + checkout booking_type

CREATE TABLE room_reservation (
    id BIGSERIAL PRIMARY KEY,
    studio_id BIGINT NOT NULL REFERENCES studio(id) ON DELETE CASCADE,
    operating_day_id BIGINT NOT NULL REFERENCES operating_day(id) ON DELETE CASCADE,
    room_id BIGINT NOT NULL REFERENCES room(id),
    checkout_token VARCHAR(64) REFERENCES booking_checkout(token) ON DELETE CASCADE,
    session_id BIGINT REFERENCES session(id) ON DELETE CASCADE,
    reserved TSTZRANGE NOT NULL,
    released_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_room_reservation_owner CHECK (num_nonnulls(checkout_token, session_id) = 1),
    CONSTRAINT excl_room_reservation_active EXCLUDE USING gist (
        room_id WITH =,
        reserved WITH &&
    ) WHERE (released_at IS NULL)
);

CREATE INDEX idx_room_reservation_day_room
    ON room_reservation(studio_id, operating_day_id, room_id)
    WHERE released_at IS NULL;

CREATE INDEX idx_room_reservation_checkout
    ON room_reservation(checkout_token)
    WHERE released_at IS NULL;

CREATE INDEX idx_room_reservation_session
    ON room_reservation(session_id)
    WHERE released_at IS NULL;

ALTER TABLE booking_checkout
    ADD COLUMN booking_type VARCHAR(16) NOT NULL DEFAULT 'FIXED_TIME';

ALTER TABLE booking_checkout
    ADD CONSTRAINT chk_booking_checkout_type CHECK (booking_type IN ('LIVE', 'FIXED_TIME'));
