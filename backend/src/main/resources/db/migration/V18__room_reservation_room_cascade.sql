-- Ticket 04/05 fix: allow permanent deletion of unused Rooms even if expired/canceled Checkout reservations existed

ALTER TABLE room_reservation DROP CONSTRAINT IF EXISTS room_reservation_room_id_fkey;
ALTER TABLE room_reservation
    ADD CONSTRAINT room_reservation_room_id_fkey
    FOREIGN KEY (room_id) REFERENCES room(id) ON DELETE CASCADE;
