CREATE TABLE price_tiers (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    CONSTRAINT uq_price_name UNIQUE(session_id,name),
    CONSTRAINT uq_price_session_id UNIQUE(session_id,id),
    CONSTRAINT fk_price_session FOREIGN KEY(session_id) REFERENCES event_sessions(id),
    CONSTRAINT ck_price_amount CHECK(amount_minor BETWEEN 0 AND 2305843009213693951),
    CONSTRAINT ck_price_currency CHECK(currency='CNY')
) ENGINE=InnoDB;

CREATE TABLE section_price_mappings (
    session_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    price_tier_id BIGINT NOT NULL,
    PRIMARY KEY(session_id,section_id),
    CONSTRAINT fk_mapping_price FOREIGN KEY(session_id,price_tier_id) REFERENCES price_tiers(session_id,id),
    CONSTRAINT fk_mapping_section FOREIGN KEY(section_id) REFERENCES sections(id)
) ENGINE=InnoDB;
