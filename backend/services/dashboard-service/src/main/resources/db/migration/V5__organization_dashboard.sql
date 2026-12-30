ALTER TABLE dashboard_workspaces ADD COLUMN organization_owned BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX dashboard_organization_lookup ON dashboard_workspaces(workspace_id, dashboard_id)
    WHERE organization_owned;
