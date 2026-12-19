ALTER TABLE booking DROP CONSTRAINT booking_state_check;
ALTER TABLE booking DROP CONSTRAINT booking_check;
ALTER TABLE booking ADD CONSTRAINT booking_state_check CHECK (state IN ('HELD','CONFIRMED','EXPIRED'));
ALTER TABLE booking ADD CONSTRAINT booking_expiry_check CHECK (
    (state IN ('HELD','EXPIRED') AND expires_at IS NOT NULL) OR (state='CONFIRMED' AND expires_at IS NULL)
);
CREATE TABLE shedlock (
    name varchar(64) PRIMARY KEY, lock_until timestamp NOT NULL,
    locked_at timestamp NOT NULL, locked_by varchar(255) NOT NULL
);
CREATE INDEX allocation_booking ON seat_allocation(booking_id) WHERE active;
CREATE TABLE booking_notification (
    booking_id uuid REFERENCES booking(id), event_type varchar(20) NOT NULL,
    owner_email varchar(254) NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (booking_id,event_type)
);
CREATE TABLE payment_attempt (
    booking_id uuid PRIMARY KEY REFERENCES booking(id), idempotency_key uuid NOT NULL UNIQUE,
    status varchar(20) NOT NULL CHECK (status='SUCCEEDED'), created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE account ADD COLUMN role varchar(10) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER','ADMIN'));
CREATE TABLE refresh_token (
    token_hash char(64) PRIMARY KEY, owner_email varchar(254) NOT NULL REFERENCES account(email),
    expires_at timestamptz NOT NULL
);
CREATE INDEX refresh_token_expiry ON refresh_token(expires_at);
