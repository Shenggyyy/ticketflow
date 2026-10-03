ALTER TABLE orders ADD CONSTRAINT uq_order_owner UNIQUE(id,user_id);
ALTER TABLE order_items ADD CONSTRAINT uq_item_order_seat UNIQUE(id,order_id,session_seat_id);

CREATE TABLE payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'INITIATED',
    provider VARCHAR(16) NOT NULL,
    provider_reference CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    idempotency_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_payment_key UNIQUE(user_id,idempotency_key),
    CONSTRAINT uq_payment_reference UNIQUE(provider_reference),
    CONSTRAINT uq_payment_order_attempt UNIQUE(order_id,id),
    CONSTRAINT fk_payment_owned_order FOREIGN KEY(order_id,user_id) REFERENCES orders(id,user_id),
    CONSTRAINT ck_payment_status CHECK(status IN ('INITIATED','SUCCEEDED','FAILED')),
    CONSTRAINT ck_payment_money CHECK(amount_minor>=0 AND currency='CNY'),
    CONSTRAINT ck_payment_simulator CHECK(provider='SIMULATOR')
) ENGINE=InnoDB;

CREATE TABLE successful_payments (
    order_id BIGINT NOT NULL PRIMARY KEY,
    attempt_id BIGINT NOT NULL UNIQUE,
    CONSTRAINT fk_successful_attempt FOREIGN KEY(order_id,attempt_id) REFERENCES payment_attempts(order_id,id)
) ENGINE=InnoDB;

CREATE TABLE tickets (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    order_item_id BIGINT NOT NULL,
    session_seat_id BIGINT NOT NULL,
    owner_user_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ISSUED',
    issued_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_ticket_item UNIQUE(order_item_id),
    CONSTRAINT uq_ticket_seat UNIQUE(session_seat_id),
    CONSTRAINT fk_ticket_owned_order FOREIGN KEY(order_id,owner_user_id) REFERENCES orders(id,user_id),
    CONSTRAINT fk_ticket_item FOREIGN KEY(order_item_id,order_id,session_seat_id) REFERENCES order_items(id,order_id,session_seat_id),
    CONSTRAINT ck_ticket_status CHECK(status IN ('ISSUED','VOIDED')),
    INDEX ix_ticket_owner_issued(owner_user_id,issued_at,id)
) ENGINE=InnoDB;

ALTER TABLE session_seats ADD CONSTRAINT fk_inventory_sold_item FOREIGN KEY(sold_order_item_id,id) REFERENCES order_items(id,session_seat_id);
