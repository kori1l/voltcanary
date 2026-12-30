CREATE TABLE organization_change_audit (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL,
    account_id UUID NOT NULL,
    actor_id UUID NOT NULL,
    target_id UUID NOT NULL,
    action VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    before_state TEXT,
    after_state TEXT,
    ai_correlation_id UUID
);
CREATE INDEX organization_audit_scope ON organization_change_audit(workspace_id,account_id,occurred_at DESC,id);
