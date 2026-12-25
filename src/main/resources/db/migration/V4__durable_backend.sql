ALTER TABLE account DROP CONSTRAINT account_role_check;
ALTER TABLE account ADD CONSTRAINT account_role_check CHECK (role IN ('USER','OPERATOR','ADMIN'));
ALTER TABLE booking ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX booking_owner_history ON booking(owner_email,created_at DESC,id);
CREATE TABLE booking_request (
    owner_email varchar(254) NOT NULL, request_key varchar(128) NOT NULL,
    request_hash char(64) NOT NULL, booking_id uuid REFERENCES booking(id),
    PRIMARY KEY(owner_email,request_key)
);
CREATE TABLE booking_outbox (
    booking_id uuid REFERENCES booking(id), event_type varchar(20) NOT NULL,
    owner_email varchar(254) NOT NULL, attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(), delivered_at timestamptz,
    last_error varchar(150), PRIMARY KEY(booking_id,event_type)
);
CREATE INDEX booking_outbox_pending ON booking_outbox(next_attempt_at) WHERE delivered_at IS NULL;
CREATE TABLE booking_ticket (
    booking_id uuid PRIMARY KEY REFERENCES booking(id), issued_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE request_rate_window (
    bucket_key varchar(100) PRIMARY KEY, window_start timestamptz NOT NULL, request_count integer NOT NULL
);
