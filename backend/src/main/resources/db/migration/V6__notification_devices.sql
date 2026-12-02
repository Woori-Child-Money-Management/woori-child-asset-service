CREATE TABLE notification_devices (
    id CHAR(36) PRIMARY KEY,
    user_id CHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL UNIQUE,
    encrypted_token VARBINARY(1024) NOT NULL,
    platform VARCHAR(32) NOT NULL,
    registered_at DATETIME(6) NOT NULL,
    disabled_at DATETIME(6) NULL,
    INDEX ix_device_owner (user_id,disabled_at,registered_at)
) ENGINE=InnoDB;
