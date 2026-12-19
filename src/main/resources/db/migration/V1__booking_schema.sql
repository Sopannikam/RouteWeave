CREATE TABLE account (
    email varchar(254) PRIMARY KEY,
    password_hash varchar(100) NOT NULL
);
CREATE TABLE trip_seat (id varchar(30) PRIMARY KEY);
CREATE TABLE booking (
    id uuid PRIMARY KEY,
    owner_email varchar(254) NOT NULL,
    state varchar(15) NOT NULL CHECK (state IN ('HELD','CONFIRMED')),
    expires_at timestamptz,
    CHECK ((state='HELD' AND expires_at IS NOT NULL) OR
           (state='CONFIRMED' AND expires_at IS NULL))
);
CREATE TABLE booking_leg (
    booking_id uuid REFERENCES booking(id),
    leg_no integer NOT NULL CHECK (leg_no BETWEEN 0 AND 1),
    bus varchar(20) NOT NULL,
    seat_no integer NOT NULL CHECK (seat_no > 0),
    start_stop integer NOT NULL CHECK (start_stop >= 0),
    end_stop integer NOT NULL CHECK (end_stop > start_stop),
    PRIMARY KEY (booking_id,leg_no)
);
CREATE TABLE seat_allocation (
    booking_id uuid REFERENCES booking(id),
    seat_id varchar(30) REFERENCES trip_seat(id),
    segment_no integer CHECK (segment_no>=0),
    active boolean NOT NULL,
    PRIMARY KEY (booking_id,seat_id,segment_no)
);
CREATE UNIQUE INDEX unique_active_allocation
    ON seat_allocation(seat_id,segment_no) WHERE active;
CREATE INDEX booking_owner ON booking(owner_email);
CREATE INDEX active_held_expiry ON booking(expires_at) WHERE state='HELD';

INSERT INTO trip_seat VALUES ('RW101:1'),('RW101:2'),('RW202:1'),('RW202:2'),('RW303:1'),('RW303:2');

-- Fictional occupied seats to reproduce the two journeys in the concept demo.
INSERT INTO booking(id,owner_email,state) VALUES
('00000000-0000-0000-0000-000000000001','sample@routeweave.test','CONFIRMED'),
('00000000-0000-0000-0000-000000000002','sample@routeweave.test','CONFIRMED'),
('00000000-0000-0000-0000-000000000003','sample@routeweave.test','CONFIRMED'),
('00000000-0000-0000-0000-000000000004','sample@routeweave.test','CONFIRMED');
INSERT INTO booking_leg VALUES
('00000000-0000-0000-0000-000000000001',0,'RW101',1,1,2),
('00000000-0000-0000-0000-000000000002',0,'RW101',2,1,2),
('00000000-0000-0000-0000-000000000003',0,'RW303',1,1,2),
('00000000-0000-0000-0000-000000000004',0,'RW303',2,0,1);
INSERT INTO seat_allocation VALUES
('00000000-0000-0000-0000-000000000001','RW101:1',1,true),
('00000000-0000-0000-0000-000000000002','RW101:2',1,true),
('00000000-0000-0000-0000-000000000003','RW303:1',1,true),
('00000000-0000-0000-0000-000000000004','RW303:2',0,true);
