CREATE TABLE notification
(
    event_id   VARCHAR(64) PRIMARY KEY,
    order_id   UUID        NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    recipient  VARCHAR(255),
    status     VARCHAR(20) NOT NULL,
    attempts   INT         NOT NULL DEFAULT 0,
    last_error VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL,
    sent_at    TIMESTAMPTZ
);

CREATE INDEX idx_notification_order_id ON notification (order_id);