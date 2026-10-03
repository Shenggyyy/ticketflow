CREATE TABLE seat_holds (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_hold_session UNIQUE(id,session_id),
    CONSTRAINT fk_hold_user FOREIGN KEY(user_id) REFERENCES users(id),
    CONSTRAINT fk_hold_inventory_sale FOREIGN KEY(session_id) REFERENCES inventory_sales(session_id),
    CONSTRAINT ck_hold_status CHECK(status IN ('ACTIVE','CONVERTED','CANCELLED','EXPIRED')),
    CONSTRAINT ck_hold_deadline CHECK(expires_at > created_at),
    INDEX ix_hold_expiry(status,expires_at,id)
) ENGINE=InnoDB;

CREATE TABLE seat_hold_items (
    hold_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    session_seat_id BIGINT NOT NULL,
    unit_amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    PRIMARY KEY(hold_id,session_seat_id),
    CONSTRAINT fk_hold_item_hold FOREIGN KEY(hold_id,session_id) REFERENCES seat_holds(id,session_id),
    CONSTRAINT fk_hold_item_inventory FOREIGN KEY(session_id,session_seat_id) REFERENCES session_seats(session_id,id),
    CONSTRAINT ck_hold_item_price CHECK(unit_amount_minor BETWEEN 0 AND 2305843009213693951 AND currency='CNY')
) ENGINE=InnoDB;

ALTER TABLE session_seats ADD CONSTRAINT fk_current_inventory_hold FOREIGN KEY(hold_id,session_id) REFERENCES seat_holds(id,session_id);
