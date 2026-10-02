ALTER TABLE seat_holds ADD CONSTRAINT uq_hold_owner_session UNIQUE(id,user_id,session_id);

CREATE TABLE orders (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    hold_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING_PAYMENT',
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    total_amount_minor BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    paid_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_order_hold UNIQUE(hold_id),
    CONSTRAINT uq_order_hold_session UNIQUE(id,hold_id,session_id),
    CONSTRAINT fk_order_owned_hold FOREIGN KEY(hold_id,user_id,session_id) REFERENCES seat_holds(id,user_id,session_id),
    CONSTRAINT ck_order_status CHECK(status IN ('PENDING_PAYMENT','PAID','CANCELLED','EXPIRED')),
    CONSTRAINT ck_order_paid CHECK((status='PAID' AND paid_at IS NOT NULL) OR (status<>'PAID' AND paid_at IS NULL)),
    CONSTRAINT ck_order_money CHECK(total_amount_minor>=0 AND currency='CNY'),
    CONSTRAINT ck_order_deadline CHECK(expires_at>created_at),
    INDEX ix_order_owner_created(user_id,created_at,id)
) ENGINE=InnoDB;

CREATE TABLE order_items (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    hold_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    session_seat_id BIGINT NOT NULL,
    unit_amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    section_name VARCHAR(80) NOT NULL,
    row_label VARCHAR(16) NOT NULL,
    seat_number VARCHAR(16) NOT NULL,
    CONSTRAINT uq_order_seat UNIQUE(order_id,session_seat_id),
    CONSTRAINT uq_order_item_seat UNIQUE(id,session_seat_id),
    CONSTRAINT fk_item_order FOREIGN KEY(order_id,hold_id,session_id) REFERENCES orders(id,hold_id,session_id),
    CONSTRAINT fk_item_hold_snapshot FOREIGN KEY(hold_id,session_seat_id) REFERENCES seat_hold_items(hold_id,session_seat_id),
    CONSTRAINT fk_item_session_seat FOREIGN KEY(session_id,session_seat_id) REFERENCES session_seats(session_id,id),
    CONSTRAINT ck_order_item_money CHECK(unit_amount_minor BETWEEN 0 AND 2305843009213693951 AND currency='CNY')
) ENGINE=InnoDB;
