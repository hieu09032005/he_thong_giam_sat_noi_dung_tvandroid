CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254) COLLATE utf8mb4_0900_bin NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE devices (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    agent_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    device_name VARCHAR(100) NOT NULL,
    paired_at DATETIME(6) NOT NULL,
    last_seen_at DATETIME(6),
    unpaired_at DATETIME(6),
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_devices_agent UNIQUE (agent_id),
    CONSTRAINT fk_devices_owner FOREIGN KEY (owner_id) REFERENCES users (id),
    CONSTRAINT chk_devices_association CHECK ((agent_id IS NULL) = (unpaired_at IS NOT NULL)),
    INDEX ix_devices_owner_active (owner_id, unpaired_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE device_pairing_codes (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    code_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6),
    revoked_at DATETIME(6),
    active_code_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (IF(consumed_at IS NULL AND revoked_at IS NULL, code_hash, NULL)) STORED,
    active_user_id BIGINT
        GENERATED ALWAYS AS (IF(consumed_at IS NULL AND revoked_at IS NULL, user_id, NULL)) STORED,
    CONSTRAINT uq_pairing_active_code UNIQUE (active_code_hash),
    CONSTRAINT uq_pairing_active_user UNIQUE (active_user_id),
    CONSTRAINT fk_pairing_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_pairing_lifecycle CHECK (consumed_at IS NULL OR revoked_at IS NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE device_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    device_id BIGINT NOT NULL,
    token_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6),
    CONSTRAINT uq_device_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_token_device FOREIGN KEY (device_id) REFERENCES devices (id),
    INDEX ix_tokens_device_active (device_id, revoked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
