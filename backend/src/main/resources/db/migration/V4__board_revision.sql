-- Monotonic counter bumped on every board change; lets clients poll cheaply and detect stale writes.
ALTER TABLE app_state ADD COLUMN revision BIGINT DEFAULT 0 NOT NULL;
