CREATE TABLE policy_document (
    id uuid PRIMARY KEY, uploaded_by varchar(254) NOT NULL REFERENCES account(email),
    filename varchar(180) NOT NULL, payload bytea NOT NULL, media_type varchar(50) NOT NULL,
    state varchar(12) NOT NULL CHECK (state IN ('QUEUED','RUNNING','READY','FAILED')),
    attempts integer NOT NULL DEFAULT 0, created_at timestamptz NOT NULL DEFAULT now(),
    next_attempt_at timestamptz NOT NULL DEFAULT now(), lease_until timestamptz, lease_token uuid,
    chunks integer NOT NULL DEFAULT 0, last_error varchar(160)
);
CREATE INDEX policy_document_pending ON policy_document(next_attempt_at) WHERE state IN ('QUEUED','RUNNING');
ALTER TABLE policy_chunk ADD COLUMN document_id uuid REFERENCES policy_document(id);
ALTER TABLE policy_chunk ADD COLUMN source_page integer;
CREATE INDEX policy_chunk_document ON policy_chunk(document_id);
