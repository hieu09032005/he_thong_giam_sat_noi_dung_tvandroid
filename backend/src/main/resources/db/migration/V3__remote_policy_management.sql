ALTER TABLE devices
    ADD COLUMN policy_revision BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_devices_policy_revision CHECK (policy_revision >= 0);

CREATE TABLE app_policies (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    device_id BIGINT NOT NULL,
    package_name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    policy_type VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    daily_limit_minutes INT,
    enabled BOOLEAN NOT NULL,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    deleted_at DATETIME(6),
    CONSTRAINT uq_app_policy_device_package UNIQUE (device_id, package_name),
    CONSTRAINT fk_app_policy_device FOREIGN KEY (device_id) REFERENCES devices (id),
    CONSTRAINT chk_app_policy_version CHECK (version > 0),
    CONSTRAINT chk_app_policy_limit CHECK (daily_limit_minutes IS NULL OR daily_limit_minutes BETWEEN 1 AND 1440),
    CONSTRAINT chk_app_policy_type CHECK (
        (policy_type = 'DAILY_TIME_LIMIT' AND daily_limit_minutes IS NOT NULL) OR
        (policy_type = 'ALWAYS_RESTRICTED' AND daily_limit_minutes IS NULL)
    ),
    INDEX ix_app_policy_device_active (device_id, deleted_at, package_name),
    INDEX ix_app_policy_device_version (device_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE policy_violations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    device_id BIGINT NOT NULL,
    policy_id BIGINT,
    policy_version BIGINT NOT NULL,
    package_name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    violation_type VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    usage_date DATE NOT NULL,
    observed_usage_millis BIGINT NOT NULL,
    daily_limit_minutes INT,
    event_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    received_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_policy_violation_device_event UNIQUE (device_id, event_id),
    CONSTRAINT fk_policy_violation_device FOREIGN KEY (device_id) REFERENCES devices (id),
    CONSTRAINT fk_policy_violation_policy FOREIGN KEY (policy_id) REFERENCES app_policies (id),
    CONSTRAINT chk_policy_violation_version CHECK (policy_version >= 0),
    CONSTRAINT chk_policy_violation_usage CHECK (observed_usage_millis >= 0),
    CONSTRAINT chk_policy_violation_limit CHECK (daily_limit_minutes IS NULL OR daily_limit_minutes BETWEEN 1 AND 1440),
    CONSTRAINT chk_policy_violation_type CHECK (violation_type IN ('LIMIT_REACHED', 'RESTRICTED')),
    INDEX ix_policy_violation_device_date (device_id, usage_date, occurred_at, id),
    INDEX ix_policy_violation_device_package (device_id, package_name, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
