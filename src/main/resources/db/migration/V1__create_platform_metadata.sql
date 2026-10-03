CREATE TABLE platform_metadata (
    metadata_key VARCHAR(64) NOT NULL,
    metadata_value VARCHAR(255) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (metadata_key)
) ENGINE = InnoDB;

INSERT INTO platform_metadata (metadata_key, metadata_value)
VALUES ('application', 'ticketflow');
