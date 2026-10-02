CREATE TABLE venues (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    address VARCHAR(255) NOT NULL,
    timezone VARCHAR(64) CHARACTER SET ascii NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;

CREATE TABLE sections (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    venue_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    display_order INT NOT NULL,
    CONSTRAINT uq_section_name UNIQUE(venue_id, name),
    CONSTRAINT fk_section_venue FOREIGN KEY(venue_id) REFERENCES venues(id),
    CONSTRAINT ck_section_order CHECK(display_order >= 0)
) ENGINE=InnoDB;

CREATE TABLE seats (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    section_id BIGINT NOT NULL,
    row_label VARCHAR(16) NOT NULL,
    seat_number VARCHAR(16) NOT NULL,
    position_in_row INT NOT NULL,
    block_key VARCHAR(40) NOT NULL,
    x_coordinate DECIMAL(9,3) NOT NULL,
    y_coordinate DECIMAL(9,3) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_seat_number UNIQUE(section_id, row_label, seat_number),
    CONSTRAINT uq_seat_position UNIQUE(section_id, row_label, position_in_row),
    CONSTRAINT fk_seat_section FOREIGN KEY(section_id) REFERENCES sections(id),
    CONSTRAINT ck_seat_position CHECK(position_in_row > 0),
    CONSTRAINT ck_seat_coordinates CHECK(x_coordinate BETWEEN 0 AND 10000 AND y_coordinate BETWEEN 0 AND 10000)
) ENGINE=InnoDB;
