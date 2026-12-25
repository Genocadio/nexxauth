-- Delivery reports for notifications: nexxnotify pushes status changes and
-- nexxauth polls as a fallback until the notification is final or the tracking
-- window ends.
ALTER TABLE notification_deliveries ADD COLUMN completed_at TIMESTAMP NULL;
ALTER TABLE notification_deliveries ADD COLUMN next_check_at TIMESTAMP NULL;
ALTER TABLE notification_deliveries ADD COLUMN check_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE notification_deliveries ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE INDEX idx_notification_deliveries_send_id ON notification_deliveries (send_id);
CREATE INDEX idx_notification_deliveries_status_next_check ON notification_deliveries (status, next_check_at);
