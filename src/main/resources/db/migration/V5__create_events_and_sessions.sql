CREATE TABLE events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(4000) NOT NULL,
    category VARCHAR(40) NOT NULL,
    poster_url VARCHAR(2048) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_event_status CHECK(status IN ('DRAFT','PUBLISHED','CLOSED'))
) ENGINE=InnoDB;

CREATE TABLE event_sessions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id BIGINT NOT NULL,
    venue_id BIGINT NOT NULL,
    start_time DATETIME(6) NOT NULL,
    sales_start_time DATETIME(6) NOT NULL,
    sales_end_time DATETIME(6) NOT NULL,
    timezone VARCHAR(64) CHARACTER SET ascii NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_session_event FOREIGN KEY(event_id) REFERENCES events(id),
    CONSTRAINT fk_session_venue FOREIGN KEY(venue_id) REFERENCES venues(id),
    CONSTRAINT ck_session_status CHECK(status IN ('DRAFT','PUBLISHED','CLOSED')),
    CONSTRAINT ck_session_window CHECK(sales_start_time < sales_end_time AND sales_end_time <= start_time),
    INDEX ix_session_event_status(event_id,status,id)
) ENGINE=InnoDB;
