CREATE TABLE organization_support_access (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL,
    account_id UUID NOT NULL,
    approver_id UUID NOT NULL,
    support_id UUID NOT NULL,
    device_id UUID NOT NULL,
    action VARCHAR(32) NOT NULL CHECK (action IN ('device.read','telemetry.read')),
    reason VARCHAR(300) NOT NULL CHECK (btrim(reason) <> ''),
    approved_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    CHECK (expires_at > approved_at),
    FOREIGN KEY (workspace_id, account_id) REFERENCES accounts(organization_workspace_id,id)
);
CREATE INDEX organization_support_scope ON organization_support_access
    (workspace_id, support_id, device_id, action, expires_at) WHERE revoked_at IS NULL;
