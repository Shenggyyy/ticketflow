CREATE TABLE inventory_sales (
    session_id BIGINT NOT NULL PRIMARY KEY,
    sales_start_time DATETIME(6) NOT NULL,
    sales_end_time DATETIME(6) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED',
    CONSTRAINT fk_inventory_session FOREIGN KEY(session_id) REFERENCES event_sessions(id),
    CONSTRAINT ck_inventory_window CHECK(sales_start_time < sales_end_time),
    CONSTRAINT ck_inventory_status CHECK(status IN ('PUBLISHED','CLOSED'))
) ENGINE=InnoDB;

CREATE TABLE session_seats (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    seat_id BIGINT NOT NULL,
    price_tier_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    section_name VARCHAR(80) NOT NULL,
    section_display_order INT NOT NULL,
    row_label VARCHAR(16) NOT NULL,
    seat_number VARCHAR(16) NOT NULL,
    position_in_row INT NOT NULL,
    block_key VARCHAR(40) NOT NULL,
    x_coordinate DECIMAL(9,3) NOT NULL,
    y_coordinate DECIMAL(9,3) NOT NULL,
    unit_amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
    hold_id BIGINT NULL,
    sold_order_item_id BIGINT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_session_physical_seat UNIQUE(session_id,seat_id),
    CONSTRAINT uq_session_inventory_id UNIQUE(session_id,id),
    CONSTRAINT fk_inventory_sale FOREIGN KEY(session_id) REFERENCES inventory_sales(session_id),
    CONSTRAINT fk_inventory_physical FOREIGN KEY(seat_id) REFERENCES seats(id),
    CONSTRAINT fk_inventory_price FOREIGN KEY(session_id,price_tier_id) REFERENCES price_tiers(session_id,id),
    CONSTRAINT ck_inventory_price CHECK(unit_amount_minor BETWEEN 0 AND 2305843009213693951 AND currency='CNY'),
    CONSTRAINT ck_inventory_seat_state CHECK(
        (status='AVAILABLE' AND hold_id IS NULL AND sold_order_item_id IS NULL)
        OR (status='HELD' AND hold_id IS NOT NULL AND sold_order_item_id IS NULL)
        OR (status='SOLD' AND hold_id IS NOT NULL AND sold_order_item_id IS NOT NULL)),
    CONSTRAINT ck_inventory_version CHECK(version >= 0),
    INDEX ix_session_status(session_id,status,id)
) ENGINE=InnoDB;
