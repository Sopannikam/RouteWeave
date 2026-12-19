CREATE EXTENSION IF NOT EXISTS vector;
CREATE TABLE policy_chunk (
    id varchar(40) PRIMARY KEY,
    operator_id varchar(40) NOT NULL,
    version varchar(15) NOT NULL,
    section varchar(80) NOT NULL,
    content text NOT NULL,
    embedding vector(1536)
);
CREATE INDEX policy_operator_version ON policy_chunk(operator_id,version);
INSERT INTO policy_chunk(id,operator_id,version,section,content) VALUES
('rw-2026-01','weave-demo','2026-01','Luggage','One cabin bag up to 7 kg and one checked bag up to 15 kg are included per passenger. Additional baggage requires operator approval.'),
('rw-2026-02','weave-demo','2026-01','Seat changes','A passenger may move to the next assigned seat only at the planned interchange stop. Crew must be informed before departure from that stop.'),
('rw-2026-03','weave-demo','2026-01','Transfers','For a planned change of bus, passengers must collect their luggage from the first vehicle and board the second with their own belongings. A minimum 15-minute transfer is recommended.'),
('rw-2026-04','weave-demo','2026-01','Cancellation','Demo bookings can be cancelled with the operator until two hours before scheduled departure. The sample policy does not specify refund amounts.'),
('rw-2026-05','weave-demo','2026-01','Accessibility','Accessibility arrangements require confirmation from the operator before booking. Accessible boarding is not guaranteed by the route planner.'),
('rw-2025-01','weave-demo','2025-01','Luggage','Historical policy: one checked bag up to 10 kg was included. This edition is no longer active.');
