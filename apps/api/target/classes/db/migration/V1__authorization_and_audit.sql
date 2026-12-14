CREATE TABLE approvals (
    id UUID PRIMARY KEY,
    correlation_id VARCHAR(128) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    operation_version VARCHAR(32) NOT NULL,
    workspace_id VARCHAR(128) NOT NULL,
    workspace_root TEXT NOT NULL,
    destination_relative_path TEXT NOT NULL,
    content TEXT NOT NULL,
    write_policy VARCHAR(32) NOT NULL,
    parameter_hash CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','APPROVED','DENIED','EXPIRED','CONSUMED','REJECTED')),
    decided_by VARCHAR(256),
    decided_at TIMESTAMPTZ,
    consumed_at TIMESTAMPTZ,
    CHECK (expires_at > created_at),
    CHECK ((status IN ('APPROVED','DENIED','CONSUMED') AND decided_at IS NOT NULL)
        OR status NOT IN ('APPROVED','DENIED','CONSUMED')),
    CHECK ((status = 'CONSUMED' AND consumed_at IS NOT NULL) OR status <> 'CONSUMED')
);

CREATE INDEX approvals_expiry_idx ON approvals (expires_at) WHERE status IN ('PENDING','APPROVED');
CREATE INDEX approvals_correlation_idx ON approvals (correlation_id);

CREATE TABLE audit_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_type VARCHAR(128) NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    approval_id UUID REFERENCES approvals(id) ON DELETE RESTRICT,
    operation_id VARCHAR(128),
    workspace_id VARCHAR(128),
    occurred_at TIMESTAMPTZ NOT NULL,
    outcome VARCHAR(128) NOT NULL
);

CREATE INDEX audit_correlation_idx ON audit_events (correlation_id, id);
CREATE INDEX audit_approval_idx ON audit_events (approval_id, id);
