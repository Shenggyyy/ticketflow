CREATE TABLE refresh_families (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_refresh_family_user UNIQUE(id, user_id),
    CONSTRAINT fk_refresh_family_user FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE refresh_sessions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    family_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    replaced_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_refresh_hash UNIQUE(token_hash),
    CONSTRAINT fk_refresh_session_family FOREIGN KEY(family_id, user_id) REFERENCES refresh_families(id, user_id),
    CONSTRAINT fk_refresh_replacement FOREIGN KEY(replaced_by) REFERENCES refresh_sessions(id),
    INDEX ix_refresh_family(family_id, id)
) ENGINE=InnoDB;
