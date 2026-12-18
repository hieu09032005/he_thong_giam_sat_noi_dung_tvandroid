CREATE TABLE policy_mutations (
    device_id BIGINT NOT NULL,
    mutation_id CHAR(36) NOT NULL,
    payload VARCHAR(768) NOT NULL,
    PRIMARY KEY (device_id, mutation_id),
    FOREIGN KEY (device_id) REFERENCES devices(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
