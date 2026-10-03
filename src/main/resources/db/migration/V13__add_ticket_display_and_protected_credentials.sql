ALTER TABLE tickets
    ADD ticket_code_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD credential_ciphertext VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD CONSTRAINT uq_ticket_credential UNIQUE(ticket_code_hash),
    ADD CONSTRAINT ck_ticket_credential_pair CHECK((ticket_code_hash IS NULL AND credential_ciphertext IS NULL) OR (ticket_code_hash IS NOT NULL AND credential_ciphertext IS NOT NULL));

CREATE TABLE ticket_snapshots (
    ticket_id BIGINT NOT NULL PRIMARY KEY,
    session_id BIGINT NOT NULL,
    event_name VARCHAR(120) NOT NULL,
    venue_name VARCHAR(120) NOT NULL,
    start_time DATETIME(6) NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    section_name VARCHAR(80) NOT NULL,
    row_label VARCHAR(16) NOT NULL,
    seat_number VARCHAR(16) NOT NULL,
    unit_amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    CONSTRAINT fk_ticket_snapshot FOREIGN KEY(ticket_id) REFERENCES tickets(id),
    CONSTRAINT fk_ticket_snapshot_session FOREIGN KEY(session_id) REFERENCES event_sessions(id),
    CONSTRAINT ck_ticket_snapshot_money CHECK(unit_amount_minor>=0 AND currency='CNY')
) ENGINE=InnoDB;

-- Existing paid entitlements retain their identities. Legacy display fields are captured at upgrade;
-- their protected credentials are initialized once on the first authorized detail request.
INSERT INTO ticket_snapshots(ticket_id,session_id,event_name,venue_name,start_time,timezone,section_name,row_label,seat_number,unit_amount_minor,currency)
SELECT t.id,o.session_id,e.name,v.name,s.start_time,s.timezone,i.section_name,i.row_label,i.seat_number,i.unit_amount_minor,i.currency
FROM tickets t JOIN order_items i ON i.id=t.order_item_id JOIN orders o ON o.id=t.order_id
JOIN event_sessions s ON s.id=o.session_id JOIN events e ON e.id=s.event_id JOIN venues v ON v.id=s.venue_id;
