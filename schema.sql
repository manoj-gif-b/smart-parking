-- SmartPark Relational Database Schema (MySQL / PostgreSQL / SQLite Compatible)
-- Team Apex · Institute of Aeronautical Engineering (ACSE01 Java OOP Hackathon)

CREATE TABLE users (
    user_id       VARCHAR(20) PRIMARY KEY,
    full_name     VARCHAR(100) NOT NULL,
    email         VARCHAR(120) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20) NOT NULL DEFAULT 'user', -- 'user' | 'admin'
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE campus_slots (
    slot_id       VARCHAR(10) PRIMARY KEY,             -- e.g. 'C-01' to 'C-16'
    zone_code     VARCHAR(10) NOT NULL,                -- 'R1' (Row 1) | 'R2' (Row 2)
    vehicle_type  VARCHAR(10) NOT NULL DEFAULT '4W',
    has_ev        BOOLEAN DEFAULT FALSE,
    is_shaded     BOOLEAN DEFAULT TRUE,
    is_accessible BOOLEAN DEFAULT FALSE,
    is_blocked    BOOLEAN DEFAULT FALSE
);

CREATE TABLE bookings (
    booking_id    VARCHAR(24) PRIMARY KEY,
    slot_id       VARCHAR(10) NOT NULL REFERENCES campus_slots(slot_id),
    user_id       VARCHAR(20) NOT NULL REFERENCES users(user_id),
    vehicle_plate VARCHAR(20) NOT NULL,
    start_time    TIMESTAMP NOT NULL,
    end_time      TIMESTAMP NOT NULL,
    status        VARCHAR(20) NOT NULL,                -- 'reserved' | 'active' | 'done' | 'released' | 'cancelled' | 'expired'
    price_inr     INT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE apartment_slots (
    apt_slot_id   VARCHAR(16) PRIMARY KEY,             -- e.g. 'APT-01'
    flat_no       VARCHAR(20) NOT NULL,
    owner_user_id VARCHAR(20) REFERENCES users(user_id),
    vehicle_type  VARCHAR(10) NOT NULL,
    is_shared     BOOLEAN DEFAULT FALSE,
    avail_window  VARCHAR(40),
    hourly_rate   INT NOT NULL DEFAULT 25,
    is_rented     BOOLEAN DEFAULT FALSE,
    renter_plate  VARCHAR(20),
    total_earned  INT NOT NULL DEFAULT 0
);

CREATE TABLE audit_logs (
    log_id        INTEGER PRIMARY KEY AUTOINCREMENT,
    event_time    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    actor         VARCHAR(60),
    action        VARCHAR(255) NOT NULL
);
