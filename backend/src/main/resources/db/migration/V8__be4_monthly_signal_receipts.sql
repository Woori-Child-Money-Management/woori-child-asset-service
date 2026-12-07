-- Durable delivery receipts: corrected monthly publications have a different delivery key.
CREATE TABLE be4_monthly_signal_receipts (
    delivery_key VARCHAR(255) PRIMARY KEY,
    processed_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
