ALTER TABLE notification
    ADD COLUMN payload BYTEA;
ALTER TABLE notification
    ADD COLUMN next_attempt_at TIMESTAMPTZ;

CREATE INDEX idx_notification_pending ON notification (next_attempt_at) WHERE status = 'PENDING';