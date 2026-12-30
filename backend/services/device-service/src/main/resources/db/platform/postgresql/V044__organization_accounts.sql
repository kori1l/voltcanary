-- Rows predating user_id may be unbound. Never infer ownership from collaboration.
ALTER TABLE accounts ADD COLUMN organization_workspace_id UUID UNIQUE;
ALTER TABLE accounts ADD CONSTRAINT account_single_owner
    CHECK ((user_id IS NULL) <> (organization_workspace_id IS NULL)) NOT VALID;
ALTER TABLE accounts ADD CONSTRAINT organization_binding
    FOREIGN KEY (organization_workspace_id, id)
    REFERENCES workspace_resource_accounts(workspace_id, account_id)
    DEFERRABLE INITIALLY DEFERRED;
