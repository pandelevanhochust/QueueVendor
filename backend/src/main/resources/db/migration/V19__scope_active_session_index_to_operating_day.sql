-- Scope one_active_session_per_room partial unique index to operating_day_id so an unfinished Session
-- left over from a prior Operating Day never blocks calling or starting Sessions on a new Operating Day.

DROP INDEX IF EXISTS one_active_session_per_room;

CREATE UNIQUE INDEX one_active_session_per_room
    ON session (operating_day_id, room_id)
    WHERE status IN ('ON_AIR', 'REMIND')
       OR (status = 'WAITING' AND called_at IS NOT NULL);
