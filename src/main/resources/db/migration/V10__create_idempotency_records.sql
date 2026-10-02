CREATE TABLE idempotency_records (
    user_id BIGINT NOT NULL,
    scope VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    idempotency_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    result_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY(user_id,scope,idempotency_key),
    CONSTRAINT fk_idempotency_user FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;
