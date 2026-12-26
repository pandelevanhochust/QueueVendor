-- Ticket follow-up: make automatic Studio Cleaning reminders opt-in (Off by default for new Studios)
ALTER TABLE studio
    ADD COLUMN cleaning_enabled BOOLEAN NOT NULL DEFAULT FALSE;
