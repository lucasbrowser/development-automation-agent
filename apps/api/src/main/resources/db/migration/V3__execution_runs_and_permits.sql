CREATE TABLE execution_runs (
    id UUID PRIMARY KEY,
    approval_id UUID NOT NULL UNIQUE REFERENCES approvals(id) ON DELETE RESTRICT,
    correlation_id VARCHAR(128) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    operation_version VARCHAR(32) NOT NULL,
    workspace_id VARCHAR(128) NOT NULL,
    workspace_root TEXT NOT NULL,
    destination_relative_path TEXT NOT NULL,
    content TEXT NOT NULL,
    write_policy VARCHAR(32) NOT NULL,
    parameter_hash CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN
        ('DISPATCHING','RUNNING','SUCCEEDED','FAILED','REJECTED','TIMED_OUT','CANCELLED','INDETERMINATE')),
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    exit_code INTEGER,
    stdout TEXT NOT NULL DEFAULT '',
    stderr TEXT NOT NULL DEFAULT '',
    CHECK ((status IN ('SUCCEEDED','FAILED','REJECTED','TIMED_OUT','CANCELLED','INDETERMINATE')
        AND finished_at IS NOT NULL) OR status IN ('DISPATCHING','RUNNING'))
);

CREATE INDEX execution_runs_correlation_idx ON execution_runs (correlation_id);
CREATE INDEX execution_runs_status_idx ON execution_runs (status, created_at);

CREATE TABLE execution_permits (
    run_id UUID PRIMARY KEY REFERENCES execution_runs(id) ON DELETE RESTRICT,
    nonce_hash CHAR(64) NOT NULL UNIQUE,
    parameter_hash CHAR(64) NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ NOT NULL,
    CHECK (expires_at > issued_at),
    CHECK (consumed_at >= issued_at)
);
