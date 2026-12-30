-- Rows predating user_id may be unbound. Never infer ownership from collaboration.
ALTER TABLE accounts ADD COLUMN organization_workspace_id UUID UNIQUE;
ALTER TABLE accounts ADD CONSTRAINT account_single_owner
    CHECK ((user_id IS NULL) <> (organization_workspace_id IS NULL));
-- H2 has no deferred foreign keys. The PostgreSQL suite verifies the association constraint.
